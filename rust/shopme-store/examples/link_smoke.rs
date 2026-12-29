//! Two installations of one identity, in two processes, over the real
//! network: the first creates the database, the second links into it with
//! nothing but the same root secret, and each sees the other's writes.
//!
//! ```sh
//! cargo run --release --example link_smoke -- first  /tmp/smoke &
//! cargo run --release --example link_smoke -- second /tmp/smoke
//! ```
use serde_json::{Value, json};
use std::{path::PathBuf, thread::sleep, time::{Duration, Instant}};

fn call(request: Value) -> Result<Value, String> {
    let response: Value = serde_json::from_str(&shopme_store::dispatch(&request.to_string())).unwrap();
    match response.get("error") {
        Some(error) => Err(error.as_str().unwrap_or_default().to_owned()),
        None => Ok(response["ok"].clone()),
    }
}

fn texts() -> Vec<String> {
    let result = call(json!({"op": "query", "sql": "SELECT text FROM entries ORDER BY position", "params": []})).unwrap();
    result["rows"].as_array().unwrap().iter().map(|row| row[0].as_str().unwrap().to_owned()).collect()
}

fn insert(text: &str, position: &str) {
    call(json!({"op": "write", "statements": [{
        "sql": "INSERT INTO entries (id, kind, text, position) VALUES (?, ?, ?, ?)",
        "params": ["item", text, position],
        "allocate": "entries",
    }]}))
    .unwrap();
}

fn wait_for(what: &str, deadline: Duration, mut done: impl FnMut() -> bool) {
    let start = Instant::now();
    while !done() {
        assert!(start.elapsed() < deadline, "timed out waiting for {what}");
        sleep(Duration::from_millis(500));
    }
    println!("ok: {what} after {:.1}s", start.elapsed().as_secs_f32());
}

fn main() {
    let mut args = std::env::args().skip(1);
    let role = args.next().expect("first | second");
    let root = PathBuf::from(args.next().expect("work directory"));
    // Stands in for the passkey, which the user has on both devices.
    let secret_file = root.join("secret");
    match role.as_str() {
        "first" => {
            let _ = std::fs::remove_dir_all(&root);
            std::fs::create_dir_all(&root).unwrap();
            let state = call(json!({"op": "init", "directory": root.join("first")})).unwrap();
            assert_eq!(state["state"], "empty");
            let secret = call(json!({"op": "generateSecret"})).unwrap();
            call(json!({"op": "create", "secret": secret})).unwrap();
            insert("from first", "V1");
            // Like after a restart of the app: from here on the secret is not in memory.
            call(json!({"op": "close"})).unwrap();
            let state = call(json!({"op": "init", "directory": root.join("first")})).unwrap();
            assert_eq!(state["state"], "ready");
            std::fs::write(&secret_file, secret.as_str().unwrap()).unwrap();
            println!("first: created");
            wait_for("the second device's entry", Duration::from_secs(120), || {
                texts().contains(&"from second".to_owned())
            });
            println!("first: {:?}", texts());
            // A later write here must reach the second device too.
            insert("late from first", "V2");
            sleep(Duration::from_secs(10));
            call(json!({"op": "close"})).unwrap();
        }
        "second" => {
            wait_for("the secret", Duration::from_secs(300), || secret_file.exists());
            let secret = std::fs::read_to_string(&secret_file).unwrap();
            let state = call(json!({"op": "init", "directory": root.join("second")})).unwrap();
            assert_eq!(state["state"], "empty");
            // Another passkey finds nobody.
            let other = call(json!({"op": "generateSecret"})).unwrap();
            assert_eq!(call(json!({"op": "link", "secret": other})).unwrap()["state"], "searching");
            wait_for("linked with the secret alone", Duration::from_secs(90), || {
                call(json!({"op": "link", "secret": secret})).unwrap()["state"] == "ready"
            });
            wait_for("the first device's entry", Duration::from_secs(120), || {
                texts().contains(&"from first".to_owned())
            });
            insert("from second", "k2");
            // Pushed by the first device, well before a periodic pull.
            wait_for("the first device's later entry", Duration::from_secs(8), || {
                texts().contains(&"late from first".to_owned())
            });
            println!("second: {:?}", texts());
            sleep(Duration::from_secs(10));
            call(json!({"op": "close"})).unwrap();
        }
        _ => panic!("first | second"),
    }
}
