//! One rocky database per installation, behind a JSON request/response
//! dispatcher that the JNI and C entry points share.
//!
//! The identity model is deliberately narrow: one passkey is one identity
//! is one database. The passkey's PRF output is the domain's root secret;
//! the owner identity is derived from it. Every installation is a linked
//! node of that one identity, so every node is trusted and full. There are
//! no invitations, partial devices or other identities.
use crate::{devices, schema};
use data_encoding::HEXLOWER;
use rocky_sdk::{
    AwaitingLink, Configuration, Database, Failure, IdentityProvider, Network, NetworkService,
    RootKey, SqlValue, transport::TransportOptions,
};
use serde_json::{Value, json};
use std::{
    path::{Path, PathBuf},
    sync::{Arc, LazyLock, Mutex},
    time::Duration,
};
use tokio::{sync::{Notify, watch}, task::AbortHandle};

static RUNTIME: LazyLock<tokio::runtime::Runtime> = LazyLock::new(|| {
    tokio::runtime::Builder::new_multi_thread()
        .worker_threads(2)
        .thread_name("shopme-store")
        .enable_all()
        .build()
        .expect("tokio runtime")
});

static STATE: LazyLock<Mutex<State>> = LazyLock::new(|| Mutex::new(State::default()));

#[derive(Default)]
struct State {
    directory: Option<PathBuf>,
    store: Option<Arc<Store>>,
    linking: Option<Linking>,
}

struct Store {
    database: Arc<Database>,
    network: Option<NetworkService>,
    /// Bumped on every committed change of the entries table.
    changes: watch::Receiver<u64>,
    /// Wakes the sync loop right after a local write.
    nudge: Arc<Notify>,
    sync: AbortHandle,
}

impl Drop for Store {
    fn drop(&mut self) {
        self.sync.abort();
    }
}

/// How often the node reconciles with its peers when nothing nudged it.
const SYNC_INTERVAL: Duration = Duration::from_secs(15);

/// A link in progress on the new device. The identity signer lives here,
/// in memory, only until the link completes or is cancelled.
struct Linking {
    contact: String,
    identity: Arc<dyn IdentityProvider>,
    pending: Arc<AwaitingLink>,
}

/// Handles one JSON request and answers `{"ok": ...}` or `{"error": ...}`.
pub fn dispatch(request: &str) -> String {
    let result = std::panic::catch_unwind(|| {
        let request: Value = serde_json::from_str(request)?;
        let op = request["op"].as_str().ok_or("missing op")?.to_owned();
        handle(&op, &request)
    });
    let response = match result {
        Ok(Ok(value)) => json!({ "ok": value }),
        Ok(Err(error)) => json!({ "error": error.to_string() }),
        Err(panic) => {
            let message = panic
                .downcast_ref::<String>()
                .cloned()
                .or_else(|| panic.downcast_ref::<&str>().map(|s| (*s).to_owned()))
                .unwrap_or_else(|| "panic".into());
            json!({ "error": format!("internal error: {message}") })
        }
    };
    response.to_string()
}

fn handle(op: &str, request: &Value) -> Result<Value, Failure> {
    match op {
        // Lifecycle -------------------------------------------------------
        "init" => init(text(request, "directory")?),
        "create" => create(secret(request)?),
        "linkStart" => link_start(secret(request)?, text(request, "contact")?),
        "linkConfirm" => link_confirm(text(request, "code")?),
        "linkCancel" => link_cancel(),
        "reset" => reset(),
        "close" => close(),
        // Keys ------------------------------------------------------------
        "phrase" => Ok(json!(RootKey::from_secret(secret(request)?).phrase())),
        // Platforms without passkeys: a fresh root secret, shown once as a phrase.
        "generateSecret" => Ok(json!(HEXLOWER.encode(&RootKey::generate().secret()))),
        "secretFromPhrase" => {
            let root = RootKey::from_phrase(text(request, "phrase")?)?;
            Ok(json!(HEXLOWER.encode(&root.secret())))
        }
        // Linking other devices, on an installed node ----------------------
        "contact" => run(async { store()?.database.session().contact().await }).map(Value::from),
        "linkRequests" => link_requests(),
        // Diagnostics: the peers this node knows and a one-off reconciliation.
        "peers" => run(async { store()?.database.session().peers().await })
            .and_then(|peers| serde_json::to_value(peers).map_err(|error| error.to_string().into())),
        "sync" => run(async { store()?.database.session().sync_once().await })
            .and_then(|report| serde_json::to_value(report).map_err(|error| error.to_string().into())),
        "approveLink" => {
            let node = text(request, "node")?.to_owned();
            let code = text(request, "code")?.to_owned();
            run(async { store()?.database.session().confirm_link(&node, &code).await })?;
            Ok(Value::Null)
        }
        "setAutomaticSync" => {
            let enabled = request.get("enabled").and_then(Value::as_bool).unwrap_or(true);
            run(async { store()?.database.session().set_automatic_sync(enabled).await })?;
            Ok(Value::Null)
        }
        // Data ------------------------------------------------------------
        "query" => query(text(request, "sql")?, params(&request["params"])?),
        "write" => write(&request["statements"]),
        "waitChange" => wait_change(
            request["since"].as_u64().unwrap_or(0),
            request["timeoutMs"].as_u64().unwrap_or(30_000),
        ),
        other => Err(format!("unknown op {other:?}").into()),
    }
}

fn run<T>(future: impl Future<Output = Result<T, Failure>>) -> Result<T, Failure> {
    RUNTIME.block_on(future)
}

fn state() -> std::sync::MutexGuard<'static, State> {
    STATE.lock().unwrap_or_else(std::sync::PoisonError::into_inner)
}

fn store() -> Result<Arc<Store>, Failure> {
    state()
        .store
        .clone()
        .ok_or_else(|| "the database is not open".into())
}

fn configuration(directory: &Path) -> Result<Configuration, Failure> {
    Ok(Configuration::new(directory, &schema::schema()?)?
        .network(Network::Owned(Arc::new(TransportOptions::default()))))
}

fn directory() -> Result<PathBuf, Failure> {
    state()
        .directory
        .clone()
        .ok_or_else(|| "call init first".into())
}

/// Remembers the data directory and opens the installation in it, if any.
/// Answers `ready` or `empty`; a half-finished link answers `empty` too,
/// after clearing it, since its continuation died with the process.
fn init(directory: &str) -> Result<Value, Failure> {
    let directory = PathBuf::from(directory);
    {
        let mut state = state();
        if state.store.is_some() {
            return Ok(json!({ "state": "ready" }));
        }
        state.directory = Some(directory.clone());
    }
    if !is_installed(&directory) {
        return Ok(json!({ "state": "empty" }));
    }
    let configuration = configuration(&directory)?;
    match run(configuration.open()) {
        Ok(opened) => {
            install(opened.database, opened.network)?;
            Ok(json!({ "state": "ready" }))
        }
        // Such as a link the process died in: only a reset helps.
        Err(error) => Ok(json!({ "state": "broken", "error": error.to_string() })),
    }
}

/// Whether `directory` holds anything; rocky refuses to create over it.
fn is_installed(directory: &Path) -> bool {
    std::fs::read_dir(directory).is_ok_and(|mut entries| entries.next().is_some())
}

fn install(database: Arc<Database>, network: Option<NetworkService>) -> Result<(), Failure> {
    if std::env::var("ENABLE_AUTO_SYNC").is_ok() {
        run(database.session().set_automatic_sync(true))?;
    }
    let events = run(database.observe_tables(Some(vec![schema::ENTRIES.into()])))?;
    let (sender, changes) = watch::channel(0_u64);
    RUNTIME.spawn(async move {
        while events.next().await.is_ok() {
            sender.send_modify(|version| *version += 1);
        }
    });
    // rocky's automatic sync is not prompt enough to push a fresh local write
    // before the app goes to the background, so reconcile after every write
    // and periodically to pick up the other devices' changes.
    let nudge = Arc::new(Notify::new());
    let sync = RUNTIME
        .spawn({
            let database = database.clone();
            let nudge = nudge.clone();
            async move {
                let mut saved = std::collections::HashSet::new();
                loop {
                    // Contacts change with the network; keep ours current and
                    // learn the others' (see `devices`).
                    if let Err(error) = devices::announce(&database).await {
                        eprintln!("shopme: announcing this device failed: {error}");
                    }
                    if let Err(error) = devices::connect(&database, &mut saved).await {
                        eprintln!("shopme: saving peers failed: {error}");
                    }
                    let _ = database.session().sync_once().await;
                    let _ = tokio::time::timeout(SYNC_INTERVAL, nudge.notified()).await;
                }
            }
        })
        .abort_handle();
    state().store = Some(Arc::new(Store {
        database,
        network,
        changes,
        nudge,
        sync,
    }));
    Ok(())
}

/// A new database under the passkey's root. This device becomes the first
/// trusted node of the owner identity derived from that root.
fn create(secret: [u8; 32]) -> Result<Value, Failure> {
    let directory = directory()?;
    if is_installed(&directory) {
        return Err("this device already holds a database".into());
    }
    let configuration = configuration(&directory)?;
    let root: Arc<dyn IdentityProvider> = Arc::new(RootKey::from_secret(secret));
    let opened = run(configuration.create_with_root(root))?;
    install(opened.database, opened.network)?;
    Ok(json!({ "state": "ready" }))
}

/// Asks the node `contact` names to link this device into the passkey's
/// identity. Answers the code both devices must show.
fn link_start(secret: [u8; 32], contact: &str) -> Result<Value, Failure> {
    let directory = directory()?;
    let configuration = configuration(&directory)?;
    let identity: Arc<dyn IdentityProvider> = Arc::new(RootKey::from_secret(secret).identity());
    let pending = match run(reaching(configuration.link(contact, identity.clone()))) {
        Ok(opened) => {
            // The other node had confirmed an earlier request of this node.
            install(opened.database, opened.network)?;
            return Ok(json!({ "state": "ready" }));
        }
        Err(error) => match error.downcast::<AwaitingLink>() {
            Ok(pending) => Arc::<AwaitingLink>::from(pending),
            Err(error) => return Err(error),
        },
    };
    let code = pending.code.clone();
    state().linking = Some(Linking {
        contact: contact.trim().to_owned(),
        identity,
        pending,
    });
    Ok(json!({ "state": "awaitingConfirmation", "code": code }))
}

/// How long linking waits for the other device. It only answers while shopme
/// runs in the foreground there: Android and iOS suspend apps in the
/// background, and rocky would otherwise wait for it indefinitely.
const REACH_TIMEOUT: Duration = Duration::from_secs(30);

async fn reaching<T>(link: impl Future<Output = Result<T, Failure>>) -> Result<T, Failure> {
    tokio::time::timeout(REACH_TIMEOUT, link).await.unwrap_or_else(|_| {
        Err("Couldn't reach your other device. Open shopme there, keep it on the Devices \
             screen, and try again"
            .into())
    })
}

/// Completes the link once the other device confirmed `code`. Until then it
/// fails with a message the caller may retry on.
fn link_confirm(code: &str) -> Result<Value, Failure> {
    let directory = directory()?;
    let configuration = configuration(&directory)?;
    let (contact, identity, pending) = {
        let state = state();
        let linking = state.linking.as_ref().ok_or("no link in progress")?;
        (
            linking.contact.clone(),
            linking.identity.clone(),
            linking.pending.clone(),
        )
    };
    let opened = run(reaching(configuration.confirm_link(&contact, identity, pending, code)))?;
    state().linking = None;
    install(opened.database, opened.network)?;
    Ok(json!({ "state": "ready" }))
}

fn link_cancel() -> Result<Value, Failure> {
    state().linking = None;
    reset()
}

/// Closes the database and deletes this device's copy. Other devices keep
/// theirs; this one can link again.
fn reset() -> Result<Value, Failure> {
    close()?;
    let directory = directory()?;
    if directory.exists() {
        std::fs::remove_dir_all(&directory)?;
    }
    Ok(Value::Null)
}

fn close() -> Result<Value, Failure> {
    let store = state().store.take();
    if let Some(store) = store {
        run(async {
            if let Some(network) = &store.network {
                network.close().await;
            }
            store.database.close().await
        })?;
    }
    Ok(Value::Null)
}

fn link_requests() -> Result<Value, Failure> {
    let discovered = run(async { store()?.database.session().discovered().await })?;
    Ok(discovered
        .links
        .into_iter()
        .map(|link| {
            json!({
                "node": link.node,
                "code": link.code,
                "received": link.received,
                "confirmed": link.confirmed,
            })
        })
        .collect())
}

fn query(sql: &str, params: Vec<SqlValue>) -> Result<Value, Failure> {
    let store = store()?;
    let rows = run(async {
        let rows = store.database.query(sql, params).await?;
        let columns = rows.columns().to_vec();
        let rows = rows.collect().await?;
        Ok::<_, Failure>((columns, rows))
    })?;
    let (columns, rows) = rows;
    Ok(json!({
        "columns": columns,
        "rows": rows
            .iter()
            .map(|row| row.values().iter().map(to_json).collect::<Vec<_>>())
            .collect::<Vec<_>>(),
    }))
}

/// Runs `statements` (`[{sql, params, allocate?}]`) in one transaction.
///
/// A statement with `"allocate": "<table>"` inserts a new row: rocky picks
/// its id, which must continue this node's creation log without gaps, and
/// it goes in front of the statement's parameters. Answers those ids in
/// statement order.
fn write(statements: &Value) -> Result<Value, Failure> {
    let statements = statements
        .as_array()
        .ok_or("statements must be an array")?
        .iter()
        .map(|statement| {
            Ok::<_, Failure>((
                text(statement, "sql")?.to_owned(),
                params(&statement["params"])?,
                statement["allocate"].as_str().map(str::to_owned),
            ))
        })
        .collect::<Result<Vec<_>, _>>()?;
    let store = store()?;
    let (token, ids) = run(async {
        let mut transaction = store.database.transaction().await?;
        let mut ids = Vec::new();
        for (sql, mut params, allocate) in statements {
            if let Some(table) = allocate {
                let id = transaction.next_id(&table, Vec::new()).await?;
                params.insert(0, SqlValue::Integer(id));
                ids.push(id);
            }
            transaction.execute(&sql, params).await?;
        }
        Ok::<_, Failure>((transaction.commit().await?, ids))
    })?;
    store.nudge.notify_one();
    Ok(json!({ "token": token.map(|token| format!("{token:?}")), "ids": ids }))
}

/// Blocks until the entries table changed after version `since`, or the
/// timeout passed. Answers the current version.
fn wait_change(since: u64, timeout_ms: u64) -> Result<Value, Failure> {
    let mut changes = store()?.changes.clone();
    let version = run(async move {
        let _ = tokio::time::timeout(
            Duration::from_millis(timeout_ms),
            changes.wait_for(|version| *version != since),
        )
        .await;
        Ok(*changes.borrow())
    })?;
    Ok(json!({ "version": version }))
}

fn text<'a>(value: &'a Value, field: &str) -> Result<&'a str, Failure> {
    value[field]
        .as_str()
        .ok_or_else(|| format!("missing {field}").into())
}

fn secret(request: &Value) -> Result<[u8; 32], Failure> {
    let bytes = HEXLOWER.decode(text(request, "secret")?.as_bytes())?;
    bytes
        .try_into()
        .map_err(|_| "the secret must be 32 bytes".into())
}

fn params(value: &Value) -> Result<Vec<SqlValue>, Failure> {
    let Some(values) = value.as_array() else {
        return Ok(Vec::new());
    };
    values
        .iter()
        .map(|value| {
            Ok(match value {
                Value::Null => SqlValue::Null,
                Value::Bool(flag) => SqlValue::Integer(i64::from(*flag)),
                Value::Number(number) => match number.as_i64() {
                    Some(integer) => SqlValue::Integer(integer),
                    None => number
                        .as_f64()
                        .and_then(SqlValue::real)
                        .ok_or("unsupported number")?,
                },
                Value::String(text) => SqlValue::Text(text.clone()),
                _ => return Err("unsupported parameter".into()),
            })
        })
        .collect()
}

fn to_json(value: &SqlValue) -> Value {
    match value {
        SqlValue::Null => Value::Null,
        SqlValue::Integer(integer) => json!(integer),
        SqlValue::Real(real) => json!(real.get()),
        SqlValue::Text(text) => json!(text),
        SqlValue::Blob(bytes) => json!(HEXLOWER.encode(bytes)),
    }
}
