//! One rocky database per installation, behind a JSON request/response
//! dispatcher that the JNI and C entry points share.
//!
//! The identity model is deliberately narrow: one passkey is one identity
//! is one database. The passkey's PRF output is the domain's root secret;
//! the owner identity is derived from it. Every installation is a linked
//! node of that one identity, so every node is trusted and full. There are
//! no invitations, partial devices or other identities.
use crate::schema;
use data_encoding::HEXLOWER;
use rocky_credentials::key_bytes;
use rocky_sdk::{
    Configuration, Database, IntoSqlValue, LinkCode, LinkRequest, PendingLink, RootKey,
    SqlValue,
};
use serde_json::{Value, json};
use std::{
    path::{Path, PathBuf},
    sync::{Arc, LazyLock, Mutex},
    time::Duration,
};
use tokio::sync::watch;

type Failure = Box<dyn std::error::Error + Send + Sync>;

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
    database: Database,
    /// Bumped on every committed change of the entries table.
    changes: watch::Receiver<u64>,
}

/// A link in progress on the new device. It holds the identity's signer, in
/// memory, only until the link completes or is cancelled.
type Linking = Arc<PendingLink>;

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
        "phrase" => Ok(json!(key_bytes::root_key(secret(request)?).phrase())),
        // Platforms without passkeys: a fresh root secret, shown once as a phrase.
        "generateSecret" => Ok(json!(HEXLOWER.encode(&key_bytes::root_secret(&RootKey::generate())))),
        "secretFromPhrase" => {
            let root = RootKey::from_phrase(text(request, "phrase")?)?;
            Ok(json!(HEXLOWER.encode(&key_bytes::root_secret(&root))))
        }
        // Linking other devices, on an installed node ----------------------
        "contact" => run(async { Ok(json!(store()?.database.contact().await?.uri)) }),
        "linkRequests" => link_requests(),
        "approveLink" => approve_link(text(request, "node")?, text(request, "code")?),
        // Diagnostics: a one-off reconciliation.
        "sync" => run(async { Ok(json!(store()?.database.sync_now().await?.to_string())) }),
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

/// Syncs live over iroh: commits go out as they happen, and the devices of a
/// database find each other.
fn configuration(directory: &Path) -> Result<Configuration, Failure> {
    Ok(Configuration::new(directory, &schema::schema()?)?
        .network(rocky_iroh::Options::default().into()))
}

fn directory() -> Result<PathBuf, Failure> {
    state()
        .directory
        .clone()
        .ok_or_else(|| "call init first".into())
}

/// Remembers the data directory and opens the installation in it, if any.
/// Answers `ready`, `empty` or `broken`: such as a half-finished link, since
/// its continuation died with the process, or a database in the format of an
/// older rocky.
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
    match run(async { Ok(configuration.open().await?) }) {
        Ok(database) => {
            install(database)?;
            Ok(json!({ "state": "ready" }))
        }
        // Only a reset helps.
        Err(error) => Ok(json!({ "state": "broken", "error": error.to_string() })),
    }
}

/// Whether `directory` holds anything; rocky refuses to create over it.
fn is_installed(directory: &Path) -> bool {
    std::fs::read_dir(directory).is_ok_and(|mut entries| entries.next().is_some())
}

fn install(database: Database) -> Result<(), Failure> {
    let mut events = run(async { Ok(database.observe(&[schema::ENTRIES]).await?) })?;
    let (sender, changes) = watch::channel(0_u64);
    RUNTIME.spawn(async move {
        while events.next().await.is_ok() {
            sender.send_modify(|version| *version += 1);
        }
    });
    state().store = Some(Arc::new(Store { database, changes }));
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
    let root = key_bytes::root_key(secret);
    let owner = Arc::new(root.identity());
    let database =
        run(async { Ok(configuration.create_with_root(Arc::new(root), owner).await?) })?;
    install(database)?;
    Ok(json!({ "state": "ready" }))
}

/// Asks the node `contact` names to link this device into the passkey's
/// identity. Answers the code both devices must show.
fn link_start(secret: [u8; 32], contact: &str) -> Result<Value, Failure> {
    let identity = Arc::new(key_bytes::root_key(secret).identity());
    let configuration = configuration(&directory()?)?.identity(identity);
    let pending = run(reaching(configuration.link(contact.trim())))?;
    let code = pending.code().to_string();
    state().linking = Some(Arc::new(pending));
    Ok(json!({ "state": "awaitingConfirmation", "code": code }))
}

/// How long linking waits for the other device. It only answers while shopme
/// runs in the foreground there: Android and iOS suspend apps in the
/// background, and rocky would otherwise wait for it indefinitely.
const REACH_TIMEOUT: Duration = Duration::from_secs(30);

async fn reaching<T>(
    link: impl Future<Output = Result<T, rocky_sdk::Error>>,
) -> Result<T, Failure> {
    match tokio::time::timeout(REACH_TIMEOUT, link).await {
        Ok(linked) => Ok(linked?),
        Err(_) => Err("Couldn't reach your other device. Open shopme there, keep it on the \
                       Devices screen, and try again"
            .into()),
    }
}

/// Completes the link once the other device confirmed `code`. Until then it
/// fails with a message the caller may retry on.
fn link_confirm(code: &str) -> Result<Value, Failure> {
    let pending = state().linking.clone().ok_or("no link in progress")?;
    if pending.code().to_string() != code {
        return Err("another link is in progress".into());
    }
    let database = run(reaching(pending.confirm()))?;
    state().linking = None;
    install(database)?;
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
        run(async { Ok(store.database.close().await?) })?;
    }
    Ok(Value::Null)
}

fn link_requests() -> Result<Value, Failure> {
    let requests = run(async { Ok(store()?.database.link_requests().await?) })?;
    Ok(requests
        .into_iter()
        .map(|LinkRequest { device, code, approved, .. }| {
            json!({
                "node": device.to_string(),
                "code": code.to_string(),
                "confirmed": approved,
            })
        })
        .collect())
}

fn approve_link(node: &str, code: &str) -> Result<Value, Failure> {
    let code: LinkCode = code.parse()?;
    run(async {
        let database = &store()?.database;
        let requests = database.link_requests().await?;
        let request = requests
            .iter()
            .find(|request| request.device.to_string() == node)
            .ok_or("the request expired")?;
        database.approve_link(request.device, &code).await?;
        Ok(Value::Null)
    })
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
/// its id, which goes in front of the statement's parameters. Answers those
/// ids in statement order.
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
    let ids = run(store.database.write(async |transaction| {
        let mut ids = Vec::new();
        for (sql, mut params, allocate) in statements {
            if let Some(table) = allocate {
                let id = transaction.next_id(&table).await?.into_sql_value();
                ids.push(to_json(&id));
                params.insert(0, id);
            }
            transaction.execute(&sql, params).await?;
        }
        Ok::<_, Failure>(ids)
    }))?;
    Ok(json!({ "ids": ids }))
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
                // Such as a row id, the way `to_json` writes it.
                Value::Object(blob) => {
                    let hex = blob.get("blob").and_then(Value::as_str);
                    SqlValue::Blob(HEXLOWER.decode(hex.ok_or("missing blob")?.as_bytes())?)
                }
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
