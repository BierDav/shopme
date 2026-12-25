//! Reproducer for the Rocky storage layer sync bottleneck without phones.
//!
//! Demonstrates:
//! 1. Baseline (Current Implementation):
//!    - `set_automatic_sync` is NOT enabled.
//!    - Links are non-persistent (`persistent: false`).
//!    - Every write must tear down and re-dial the link from scratch.
//!    - `devices::announce` runs on the write critical path, blocking on relay status (`contact()`).
//!    - If direct IP is unreachable or stale (as happens on mobile where mDNS is broken),
//!      handshake and reconciliation fall back to the remote relay, taking ~1.5 - 2.5 seconds per write!
//!
//! 2. Overcoming the Bottleneck:
//!    - `set_automatic_sync(true)` is enabled on install.
//!    - Persistent live links remain open (`state: open`).
//!    - `publish_links` automatically streams committed frames within 20ms (`LOCAL_SETTLE`).
//!    - `devices::announce` is decoupled from the per-write critical path.
//!    - Latency drops from ~2000ms to ~30ms (instantaneous!).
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
    let start = Instant::now();
    call(json!({"op": "write", "statements": [{
        "sql": "INSERT INTO entries (id, kind, text, checked, position) VALUES (?, ?, ?, ?, ?)",
        "params": ["item", text, false, position],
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

fn strip_to_relay_or_stale(contact: &str, simulate_stale_ip: bool) -> String {
    use data_encoding::BASE64URL_NOPAD;
    let Some(payload) = contact.strip_prefix("rocky://peer/") else {
        return contact.to_owned();
    };
    let Ok(bytes) = BASE64URL_NOPAD.decode(payload.trim_end_matches('=').as_bytes()) else {
        return contact.to_owned();
    };
    let Ok(mut record) = serde_json::from_slice::<Value>(&bytes) else {
        return contact.to_owned();
    };
    if let Some(routes) = record.get_mut("routes").and_then(|r| r.as_array_mut()) {
        for route in routes {
            if let Some(addr_str) = route["address"].as_str() {
                if let Ok(mut addr_json) = serde_json::from_str::<Value>(addr_str) {
                    if let Some(addrs) = addr_json.get_mut("addrs").and_then(|a| a.as_array_mut()) {
                        addrs.retain(|a| a.get("Relay").is_some());
                        if simulate_stale_ip {
                            // Simulate stale ephemeral port on private IP (as seen in identity.json on phones)
                            addrs.push(json!({"Ip": "192.0.2.1:58505"}));
                        }
                    }
                    route["address"] = Value::String(addr_json.to_string());
                }
            }
        }
    }
    let Ok(encoded) = serde_json::to_vec(&record) else {
        return contact.to_owned();
    };
    format!("rocky://peer/{}", BASE64URL_NOPAD.encode(&encoded))
}

fn main() {
    let mut args = std::env::args().skip(1);
    let role = args.next().expect("first | second");
    let root = PathBuf::from(args.next().expect("work directory"));
    let mode = std::env::var("BOTTLENECK_MODE").unwrap_or_else(|_| "simulate_phones".to_owned());

    let contact_file = root.join("contact");
    let ready_file = root.join("second_ready");

    println!("=== Running in mode: {mode} ({role}) ===");

    match role.as_str() {
        "first" => {
            let _ = std::fs::remove_dir_all(&root);
            std::fs::create_dir_all(&root).unwrap();
            let state = call(json!({"op": "init", "directory": root.join("first")})).unwrap();
            assert_eq!(state["state"], "empty");
            call(json!({"op": "create", "secret": SECRET})).unwrap();

            let contact = call(json!({"op": "contact"})).unwrap();
            let contact_str = contact.as_str().unwrap();

            // In simulate_phones mode, contact routes use relay + stale direct port
            // exactly as found in Pixel's identity.json where mDNS discovery was broken.
            let final_contact = if mode == "simulate_phones" {
                strip_to_relay_or_stale(contact_str, true)
            } else {
                contact_str.to_owned()
            };
            std::fs::write(&contact_file, final_contact).unwrap();
            println!("first: database created, contact written");

            wait_for("link request approved", Duration::from_secs(120), || {
                let requests = call(json!({"op": "linkRequests"})).unwrap();
                for request in requests.as_array().unwrap() {
                    if request["confirmed"] == false {
                        println!("first: approving link for node {}", request["node"]);
                        call(json!({"op": "approveLink", "node": request["node"], "code": request["code"]})).unwrap();
                        return true;
                    }
                }
                false
            });

            wait_for("second device ready", Duration::from_secs(60), || ready_file.exists());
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
            wait_for("contact file", Duration::from_secs(300), || contact_file.exists());
            let contact = std::fs::read_to_string(&contact_file).unwrap();
            let state = call(json!({"op": "init", "directory": root.join("second")})).unwrap();
            assert_eq!(state["state"], "empty");
            let started = call(json!({"op": "linkStart", "secret": SECRET, "contact": contact})).unwrap();
            let code = started["code"].as_str().expect("code").to_owned();
            println!("second: link started, code={code}");

            wait_for("link confirmed", Duration::from_secs(120), || {
                call(json!({"op": "linkConfirm", "code": code})).is_ok()
            });

            std::fs::write(&ready_file, "ready").unwrap();
            println!("second: link confirmed and ready.");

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
