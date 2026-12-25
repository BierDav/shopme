//! Every installation publishes its contact in the replicated `devices`
//! table and saves the other installations' contacts as peers.
//!
//! rocky dials only saved contacts. Linking saves the old device's contact
//! on the new one, but not the other way around, so without this the old
//! device would never push its writes: they would only travel when the
//! other devices pull. With every contact saved everywhere, any device
//! reaches any other.
use crate::schema::DEVICES;
use data_encoding::{BASE64URL, BASE64URL_NOPAD};
use rocky_sdk::{Database, Failure, SqlValue};
use serde_json::Value;
use std::collections::HashSet;

/// The node key a `rocky://peer/` contact names.
pub fn contact_node(contact: &str) -> Option<String> {
    let payload = contact.strip_prefix("rocky://peer/")?;
    let bytes = BASE64URL_NOPAD
        .decode(payload.trim_end_matches('=').as_bytes())
        .or_else(|_| BASE64URL.decode(payload.as_bytes()))
        .ok()?;
    let record: Value = serde_json::from_slice(&bytes).ok()?;
    record["node"].as_str().map(str::to_owned)
}

fn text(value: &SqlValue) -> Option<&str> {
    match value {
        SqlValue::Text(text) => Some(text),
        _ => None,
    }
}

/// Writes this node's current contact, if the table does not hold it yet.
pub async fn announce(database: &Database) -> Result<(), Failure> {
    let contact = database.session().contact().await?;
    let node = contact_node(&contact).ok_or("unreadable own contact")?;
    let rows = database
        .query(
            &format!("SELECT contact FROM {DEVICES} WHERE node = ?"),
            vec![SqlValue::Text(node.clone())],
        )
        .await?
        .collect()
        .await?;
    let known = rows.first().and_then(|row| row.values().first().and_then(text).map(str::to_owned));
    if known.as_deref() == Some(contact.as_str()) {
        return Ok(());
    }
    let mut transaction = database.transaction().await?;
    if known.is_some() {
        transaction
            .execute(
                &format!("UPDATE {DEVICES} SET contact = ? WHERE node = ?"),
                vec![SqlValue::Text(contact), SqlValue::Text(node)],
            )
            .await?;
    } else {
        // Row ids carry their author's number; only rocky knows ours.
        let id = transaction.next_id(DEVICES, Vec::new()).await?;
        transaction
            .execute(
                &format!("INSERT INTO {DEVICES} (id, node, contact) VALUES (?, ?, ?)"),
                vec![SqlValue::Integer(id), SqlValue::Text(node), SqlValue::Text(contact)],
            )
            .await?;
    }
    transaction.commit().await?;
    Ok(())
}

/// Saves every other device's contact as a peer, once per contact.
pub async fn connect(database: &Database, saved: &mut HashSet<String>) -> Result<(), Failure> {
    let own = contact_node(&database.session().contact().await?);
    let rows = database
        .query(&format!("SELECT node, contact FROM {DEVICES}"), Vec::new())
        .await?
        .collect()
        .await?;
    for row in &rows {
        let values = row.values();
        let (Some(node), Some(contact)) = (values.first().and_then(text), values.get(1).and_then(text))
        else {
            continue;
        };
        if own.as_deref() == Some(node) || saved.contains(contact) {
            continue;
        }
        if database.session().add_peer(contact).await.is_ok() {
            saved.insert(contact.to_owned());
        }
    }
    Ok(())
}
