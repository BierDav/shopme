//! One Rocky database per installation. The original device issues a
//! single-use invitation. Scanning it enrolls a new full-access member
//! with its own identity without transferring an owner's keys.
use crate::schema;
use data_encoding::HEXLOWER;
use qrcode::{Color, QrCode};
use rocky_sdk::{
    Access, Configuration, Database, ErrorKind, IdentityKey, IntoSqlValue, InvitationCode,
    InvitationId, Invite, SqlValue,
};
use serde_json::{Value, json};
use std::{
    path::{Path, PathBuf},
    sync::{
        Arc, LazyLock, Mutex,
        atomic::{AtomicU64, Ordering},
    },
    time::Duration,
};
use tokio::sync::{Notify, watch};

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
        "create" => create(),
        "canInvite" => run(async { Ok(json!(store()?.database.me().await?.admin)) }),
        "invite" => invite(),
        "invitationStatus" => invitation_status(text(request, "id")?.parse()?),
        "cancelInvitation" => cancel_invitation(text(request, "id")?.parse()?),
        "link" => link(text(request, "code")?),
        "linkCancel" => link_cancel(),
        "reset" => reset(),
        "close" => close(),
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

/// Existing installations keep their database and enrollment on upgrade.
fn init(directory: &str) -> Result<Value, Failure> {
    let directory = PathBuf::from(directory);
    {
        let mut state = state();
        if state.store.is_some() {
            return Ok(json!({ "state": "ready" }));
        }
        state.directory = Some(directory.clone());
    }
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

fn create() -> Result<Value, Failure> {
    let directory = directory()?;
    if is_installed(&directory) {
        return Err("this device already holds a database".into());
    }
    let config = configuration(&directory)?;
    install(run(async { Ok(config.create().await?.database) })?)?;
    Ok(json!({ "state": "ready" }))
}

const QR_PREFIX: &str = "shopme:1:";
const INVITATION_LIFETIME: Duration = Duration::from_secs(300);

fn invite() -> Result<Value, Failure> {
    let store = store()?;
    let invite = Invite::new(Access::Full).valid_for(INVITATION_LIFETIME);
    let issued = run(async { Ok(store.database.invite(invite).await?) })?;
    let code = format!("{QR_PREFIX}{}", issued.code);
    let qr = match QrCode::new(code.as_bytes()) {
        Ok(qr) => qr,
        Err(error) => {
            let _ = cancel_invitation(issued.id);
            return Err(error.into());
        }
    };
    let modules: String = qr.to_colors().iter()
        .map(|&color| if color == Color::Dark { '1' } else { '0' })
        .collect();
    Ok(json!({ "id": issued.id, "code": code, "size": qr.width(), "modules": modules }))
}

fn invitation_status(id: InvitationId) -> Result<Value, Failure> {
    let invitations = run(async { Ok(store()?.database.invitations().await?) })?;
    Ok(json!(match invitations.iter().find(|invite| invite.id == id) {
        Some(invite) if invite.redeemed_by.is_some() => "linked",
        Some(_) => "waiting",
        None => "expired",
    }))
}

fn cancel_invitation(id: InvitationId) -> Result<Value, Failure> {
    run(async { Ok(store()?.database.cancel_invitation(id).await?) })?;
    Ok(Value::Null)
}

/// Only promote an enrolled database. Failed scans leave the welcome screen usable.
fn link(code: &str) -> Result<Value, Failure> {
    static NEXT: AtomicU64 = AtomicU64::new(0);
    let directory = directory()?;
    if is_installed(&directory) {
        return Err("this device already holds a database".into());
    }
    let invite: InvitationCode = code.strip_prefix(QR_PREFIX).ok_or("not a Shopme QR code")?.parse()?;
    let attempts = attempts(&directory);
    let attempt = attempts.join(NEXT.fetch_add(1, Ordering::Relaxed).to_string());
    let config = configuration(&attempt)?.identity(Arc::new(IdentityKey::generate()));
    let cancelled = Arc::new(Notify::new());
    state().linking = Some(cancelled.clone());
    let linked = RUNTIME.block_on(async {
        tokio::select! {
            result = tokio::time::timeout(Duration::from_secs(60), config.join(&invite)) => Some(result),
            () = cancelled.notified() => None,
        }
    });
    state().linking = None;
    let Some(result) = linked else {
        return Ok(json!({ "state": "cancelled" }));
    };
    match result? {
        Ok(database) => run(async { Ok(database.close().await?) })?,
        // Rocky has enrolled and closed this replica. Opening it resumes the initial pull.
        Err(error) if matches!(error.kind(), ErrorKind::JoinIncomplete { .. }) => {}
        Err(error) => return Err(error.into()),
    }
    let _ = std::fs::remove_dir(&directory);
    std::fs::rename(attempt, &directory)?;
    let config = configuration(&directory)?;
    install(run(async { Ok(config.open().await?) })?)?;
    let _ = clear(&attempts);
    Ok(json!({ "state": "ready" }))
}

fn attempts(directory: &Path) -> PathBuf {
    directory.with_added_extension("link")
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
