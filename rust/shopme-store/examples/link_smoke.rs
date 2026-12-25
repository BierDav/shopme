//! Two installations of one identity, in two processes, over real iroh:
//! the first creates the database, the second links into it with the same
//! root secret, and each sees the other's writes.
//!
//! ```sh
//! cargo run --release --example link_smoke -- first  /tmp/smoke &
//! cargo run --release --example link_smoke -- second /tmp/smoke
//! ```
use serde_json::{Value, json};
use std::{path::PathBuf, thread::sleep, time::{Duration, Instant}};

/// A fixed root secret, standing in for the passkey's PRF output.
const SECRET: &str = "5d1a0c3f9e2b4a6d8c7e1f3a5b9d2c4e6f8a1b3c5d7e9f2a4c6e8b1d3f5a7c9e";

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
        "sql": "INSERT INTO entries (id, kind, text, checked, position) VALUES (?, ?, ?, ?, ?)",
        "params": ["item", text, false, position],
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
    let contact_file = root.join("contact");
    match role.as_str() {
        "first" => {
            let _ = std::fs::remove_dir_all(&root);
            std::fs::create_dir_all(&root).unwrap();
            let state = call(json!({"op": "init", "directory": root.join("first")})).unwrap();
            assert_eq!(state["state"], "empty");
            call(json!({"op": "create", "secret": SECRET})).unwrap();
            insert("from first", "V1");
            let contact = call(json!({"op": "contact"})).unwrap();
            std::fs::write(&contact_file, contact.as_str().unwrap()).unwrap();
            println!("first: created, contact written");
            let mut approved = false;
            wait_for("link request, approved", Duration::from_secs(120), || {
                let requests = call(json!({"op": "linkRequests"})).unwrap();
                for request in requests.as_array().unwrap() {
                    if request["confirmed"] == false {
                        println!("first: approving code {}", request["code"]);
                        call(json!({"op": "approveLink", "node": request["node"], "code": request["code"]})).unwrap();
                        approved = true;
                    }
                }
                approved
            });
            wait_for("the second device's entry", Duration::from_secs(60), || {
                texts().contains(&"from second".to_owned())
            });
            println!("first: {:?}", texts());
            wait_for("both devices announced", Duration::from_secs(30), || {
                let rows = call(json!({"op": "query", "sql": "SELECT count(*) FROM devices", "params": []})).unwrap();
                rows["rows"][0][0] == 2
            });
            // A later write here must reach the second device too.
            insert("late from first", "V2");
            sleep(Duration::from_secs(3));
            let peers = call(json!({"op": "peers"})).unwrap();
            for peer in peers.as_array().unwrap() {
                println!("first: peer {} {}", peer["node"], peer["choice"]);
            }
            sleep(Duration::from_secs(10));
            call(json!({"op": "close"})).unwrap();
        }
        "second" => {
            wait_for("contact", Duration::from_secs(300), || contact_file.exists());
            let contact = std::fs::read_to_string(&contact_file).unwrap();
            let state = call(json!({"op": "init", "directory": root.join("second")})).unwrap();
            assert_eq!(state["state"], "empty");
            let started = call(json!({"op": "linkStart", "secret": SECRET, "contact": contact})).unwrap();
            let code = started["code"].as_str().expect("a confirmation code").to_owned();
            println!("second: shows code {code}");
            wait_for("link confirmed", Duration::from_secs(120), || {
                match call(json!({"op": "linkConfirm", "code": code})) {
                    Ok(_) => true,
                    Err(error) => {
                        println!("second: not yet: {error}");
                        false
                    }
                }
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
            // The write nudges a sync; no explicit one here.
            sleep(Duration::from_secs(10));
            call(json!({"op": "close"})).unwrap();
        }
        _ => panic!("first | second"),
    }
}
