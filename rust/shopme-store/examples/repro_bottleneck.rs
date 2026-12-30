//! Measures how long a write takes to another device, without phones.
//!
//! Usage:
//! ```sh
//! cargo run --release --example repro_bottleneck -- first  /tmp/repro &
//! cargo run --release --example repro_bottleneck -- second /tmp/repro
//! ```

use serde_json::{Value, json};
use std::{
    path::PathBuf,
    thread::sleep,
    time::{Duration, Instant},
};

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
    let start = Instant::now();
    call(json!({"op": "write", "statements": [{
        "sql": "INSERT INTO entries (id, kind, text, position) VALUES (?, ?, ?, ?)",
        "params": ["item", text, position],
        "allocate": "entries",
    }]}))
    .unwrap();
    println!("  write({text}) committed locally in {:.2}ms", start.elapsed().as_secs_f64() * 1000.0);
}

fn wait_for(what: &str, deadline: Duration, mut done: impl FnMut() -> bool) -> Duration {
    let start = Instant::now();
    while !done() {
        assert!(start.elapsed() < deadline, "timed out waiting for {what}");
        sleep(Duration::from_millis(5));
    }
    let elapsed = start.elapsed();
    println!("ok: {what} after {:.3}s", elapsed.as_secs_f64());
    elapsed
}

fn main() {
    let mut args = std::env::args().skip(1);
    let role = args.next().expect("first | second");
    let root = PathBuf::from(args.next().expect("work directory"));
    let code_file = root.join("invitation");
    let ready_file = root.join("second_ready");

    match role.as_str() {
        "first" => {
            let _ = std::fs::remove_dir_all(&root);
            std::fs::create_dir_all(&root).unwrap();
            let state = call(json!({"op": "init", "directory": root.join("first")})).unwrap();
            assert_eq!(state["state"], "empty");
            call(json!({"op":"create"})).unwrap();
            let ticket = call(json!({"op":"invite"})).unwrap();
            std::fs::write(root.join("pending"), ticket["code"].as_str().unwrap()).unwrap();
            std::fs::rename(root.join("pending"), &code_file).unwrap();
            println!("first: database created");

            wait_for("second device ready", Duration::from_secs(120), || ready_file.exists());
            println!("first: both devices linked and ready.");

            // Give a short pause
            sleep(Duration::from_millis(500));

            // Perform 3 consecutive writes from first -> second to measure arrival latency
            for i in 1..=3 {
                println!("\n--- Test Write #{i} ---");
                let item_text = format!("item-from-first-{i}");
                let marker = root.join(format!("wrote_{i}"));
                let done_marker = root.join(format!("received_{i}"));

                let micros = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap().as_micros();
                std::fs::write(&marker, format!("{micros}")).unwrap();

                let t_start = Instant::now();
                insert(&item_text, &format!("V{i}"));

                wait_for(&format!("second received {item_text}"), Duration::from_secs(30), || {
                    done_marker.exists()
                });
                println!("first: round #{i} completed in {:.2}ms total", t_start.elapsed().as_secs_f64() * 1000.0);
                sleep(Duration::from_millis(500));
            }

            println!("\nfirst: all writes finished successfully. Closing.");
            call(json!({"op": "close"})).unwrap();
        }
        "second" => {
            wait_for("the invitation", Duration::from_secs(300), || code_file.exists());
            let code = std::fs::read_to_string(&code_file).unwrap();
            let state = call(json!({"op": "init", "directory": root.join("second")})).unwrap();
            assert_eq!(state["state"], "empty");
            assert!(call(json!({"op": "link", "code": "not a Shopme code"})).is_err());
            assert_eq!(call(json!({"op":"link", "code":code})).unwrap()["state"], "ready");
            assert_eq!(call(json!({"op":"canInvite"})).unwrap(), false);
            std::fs::write(&ready_file, "ready").unwrap();
            println!("second: linked and ready.");

            for i in 1..=3 {
                let item_text = format!("item-from-first-{i}");
                let marker = root.join(format!("wrote_{i}"));
                let done_marker = root.join(format!("received_{i}"));

                wait_for(&format!("write marker #{i}"), Duration::from_secs(30), || marker.exists());
                let wrote_micros: u128 = std::fs::read_to_string(&marker).unwrap().trim().parse().unwrap();

                let check_start = Instant::now();
                let mut version = call(json!({"op": "waitChange", "since": 0, "timeoutMs": 10})).unwrap()["version"].as_u64().unwrap();
                let mut checks = 0;
                while !texts().contains(&item_text) {
                    checks += 1;
                    let res = call(json!({"op": "waitChange", "since": version, "timeoutMs": 50})).unwrap();
                    version = res["version"].as_u64().unwrap();
                }
                let now_micros = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap().as_micros();
                let latency_ms = (now_micros.saturating_sub(wrote_micros)) as f64 / 1000.0;
                std::fs::write(&done_marker, "ok").unwrap();

                println!("second: >>> {item_text} ARRIVED! End-to-end latency: {:.2}ms (checks: {checks}, waitChange: {:.2}ms) <<<",
                    latency_ms, check_start.elapsed().as_secs_f64() * 1000.0);
            }

            println!("\nsecond: all items received. Closing.");
            call(json!({"op": "close"})).unwrap();
        }
        _ => panic!("first | second"),
    }
}
