//! One rocky database per installation, behind a JSON request/response
//! dispatcher that the JNI and C entry points share.
//!
//! The identity model is deliberately narrow: one passkey is one identity
//! is one database. The passkey's PRF output is the domain's root secret;
//! the owner identity is derived from it. Every installation is a linked
//! node of that one identity, so every node is trusted and full. There are
//! no invitations, partial devices or other identities.
//!
//! The passkey is all that a new device needs: see [`rendezvous`] for how it
//! finds the others, and [`welcome`] for how they let it in.
use crate::{
    rendezvous::{self, RendezvousKey},
    schema,
};
use data_encoding::HEXLOWER;
use rocky_credentials::key_bytes;
use rocky_sdk::{
    Configuration, Database, ErrorKind, IdentityProvider, IntoSqlValue, LinkError, PersonId, RootKey, SqlValue,
};
use serde_json::{Value, json};
use std::{
    path::{Path, PathBuf},
    sync::{
        Arc, LazyLock, Mutex,
        atomic::{AtomicU64, Ordering},
    },
    time::{Duration, Instant, SystemTime},
};
use tokio::{
    sync::{Notify, watch},
    task::JoinHandle,
};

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
    /// Stops the [`link`] in progress.
    linking: Option<Arc<Notify>>,
}

struct Store {
    database: Database,
    /// Bumped on every committed change of the entries table.
    changes: watch::Receiver<u64>,
    /// Lets new devices of the passkey in while the database is open.
    welcome: JoinHandle<()>,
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
        "link" => link(secret(request)?),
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
/// Answers `ready`, `empty` or `broken`, such as a database in the format of
/// an older rocky.
fn init(directory: &str) -> Result<Value, Failure> {
    let directory = PathBuf::from(directory);
    {
        let mut state = state();
        if state.store.is_some() {
            return Ok(json!({ "state": "ready" }));
        }
        state.directory = Some(directory.clone());
    }
    // Left from a link that the app was closed during.
    let _ = clear(&attempts(&directory));
    if !is_installed(&directory) {
        return Ok(json!({ "state": "empty" }));
    }
    let configuration = configuration(&directory)?;
    match run(async { Ok(configuration.open().await) })? {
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
    let person = run(async { Ok(database.me().await?.person) })?;
    let welcome = RUNTIME.spawn(welcome(database.clone(), RendezvousKey::of(person)));
    state().store = Some(Arc::new(Store { database, changes, welcome }));
    Ok(())
}

/// Lets every new device of the passkey in, as long as shopme is open here.
/// Rocky only takes requests that the passkey's identity signed, so there is
/// nothing left to ask the user.
async fn welcome(database: Database, key: RendezvousKey) {
    let approve = async {
        loop {
            // It fails while the database is busy, and works the next time.
            for request in database.link_requests().await.unwrap_or_default() {
                if !request.approved {
                    let _ = database.approve_link(request.device, &request.code).await;
                }
            }
            tokio::time::sleep(Duration::from_millis(500)).await;
        }
    };
    let announce = async {
        let mut announced: Option<(String, SystemTime)> = None;
        loop {
            // Wall clock: the other one stands still while a phone sleeps.
            let due = |at: &SystemTime| at.elapsed().is_ok_and(|age| age >= ANNOUNCE);
            if let Ok(contact) = database.contact().await
                && announced.as_ref().is_none_or(|(last, at)| *last != contact.uri || due(at))
                && key.announce(contact.node.as_bytes(), &contact.uri).await.is_ok()
            {
                announced = Some((contact.uri, SystemTime::now()));
            }
            tokio::time::sleep(Duration::from_secs(5)).await;
        }
    };
    tokio::join!(approve, announce);
}

/// How often an open device looks whether its record is still there.
const ANNOUNCE: Duration = Duration::from_secs(60);
const _: () = assert!(ANNOUNCE.as_secs() < rendezvous::REFRESH.as_secs());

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

/// Looks once for the other devices of the passkey and links through the first
/// that answers. Answers `ready`, or `searching` if none is open right now,
/// with a `problem` if the lookup service can't be reached.
fn link(secret: [u8; 32]) -> Result<Value, Failure> {
    let directory = directory()?;
    if is_installed(&directory) {
        return Err("this device already holds a database".into());
    }
    let identity = key_bytes::root_key(secret).identity();
    let key = RendezvousKey::of(PersonId::of(&identity)?);
    let identity: Arc<dyn IdentityProvider> = Arc::new(identity);
    let attempts = attempts(&directory);
    let cancelled = Arc::new(Notify::new());
    state().linking = Some(cancelled.clone());
    let linked = RUNTIME.block_on(async {
        tokio::select! {
            linked = link_any(&attempts, &identity, &key) => linked,
            () = cancelled.notified() => Ok(None),
        }
    });
    state().linking = None;
    let answer = match linked {
        Ok(Some((attempt, database))) => {
            run(async { Ok(database.close().await?) })?;
            // Fails unless the directory is empty, and then the next line does as well.
            let _ = std::fs::remove_dir(&directory);
            std::fs::rename(attempt, &directory)?;
            let configuration = configuration(&directory)?;
            install(run(async { Ok(configuration.open().await?) })?)?;
            Ok(json!({ "state": "ready" }))
        }
        Ok(None) => Ok(json!({ "state": "searching" })),
        Err(LinkFailure::Lookup(error)) => {
            Ok(json!({ "state": "searching", "problem": error.to_string() }))
        }
        Err(LinkFailure::Refused(error)) => Err(error),
    };
    // An abandoned attempt may still write there. `init` deletes the rest.
    let _ = clear(&attempts);
    answer
}

/// Holds one directory for each attempt to link. Rocky goes on with an attempt
/// that we gave up, so the next one can't have the same directory, and neither
/// can the database.
fn attempts(directory: &Path) -> PathBuf {
    directory.with_added_extension("link")
}

enum LinkFailure {
    /// Most likely there is no internet; worth another try.
    Lookup(Failure),
    /// Another device answered, and trying again won't help.
    Refused(Failure),
}

/// The linked database and the attempt's directory that it is in.
async fn link_any(
    attempts: &Path,
    identity: &Arc<dyn IdentityProvider>,
    key: &RendezvousKey,
) -> Result<Option<(PathBuf, Database)>, LinkFailure> {
    static NEXT: AtomicU64 = AtomicU64::new(0);
    let mut refused = None;
    for contact in key.contacts().await.map_err(LinkFailure::Lookup)? {
        let attempt = attempts.join(NEXT.fetch_add(1, Ordering::Relaxed).to_string());
        let configuration = configuration(&attempt)
            .map_err(LinkFailure::Refused)?
            .identity(identity.clone());
        match link_through(&configuration, &contact).await {
            Ok(Some(database)) => return Ok(Some((attempt, database))),
            Ok(None) => {}
            Err(error) => refused = Some(error),
        }
    }
    match refused {
        Some(error) => Err(LinkFailure::Refused(error.into())),
        None => Ok(None),
    }
}

/// How long an open device may take to answer. Phones suspend apps in the
/// background, and rocky would wait for them indefinitely.
const ANSWER: Duration = Duration::from_secs(10);
/// How long it may take to send what a new device needs to start.
const HANDOVER: Duration = Duration::from_secs(30);

/// `None` if the device behind `contact` is not there anymore.
async fn link_through(
    configuration: &Configuration,
    contact: &str,
) -> Result<Option<Database>, rocky_sdk::Error> {
    let gone = |error: &rocky_sdk::Error| {
        error.retryable() || matches!(error.kind(), ErrorKind::Service(_))
    };
    let pending = match tokio::time::timeout(ANSWER, configuration.link(contact)).await {
        Ok(Ok(pending)) => pending,
        Ok(Err(error)) if !gone(&error) => return Err(error),
        Ok(Err(_)) | Err(_) => return Ok(None),
    };
    let asked = Instant::now();
    loop {
        match tokio::time::timeout(HANDOVER, pending.confirm()).await {
            Ok(Ok(database)) => return Ok(Some(database)),
            // The other device approves within a moment, see `welcome`.
            Ok(Err(error)) if *error.kind() == ErrorKind::Link(LinkError::NotApproved) => {
                if asked.elapsed() > ANSWER {
                    return Ok(None);
                }
                tokio::time::sleep(Duration::from_millis(300)).await;
            }
            Ok(Err(error)) if !gone(&error) => return Err(error),
            Ok(Err(_)) | Err(_) => return Ok(None),
        }
    }
}

fn link_cancel() -> Result<Value, Failure> {
    if let Some(linking) = state().linking.take() {
        linking.notify_one();
    }
    Ok(Value::Null)
}

fn clear(directory: &Path) -> Result<(), Failure> {
    if directory.exists() {
        std::fs::remove_dir_all(directory)?;
    }
    Ok(())
}

/// Closes the database and deletes this device's copy. Other devices keep
/// theirs; this one can link again.
fn reset() -> Result<Value, Failure> {
    close()?;
    clear(&directory()?)?;
    Ok(Value::Null)
}

fn close() -> Result<Value, Failure> {
    let store = state().store.take();
    if let Some(store) = store {
        store.welcome.abort();
        run(async { Ok(store.database.close().await?) })?;
    }
    Ok(Value::Null)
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
