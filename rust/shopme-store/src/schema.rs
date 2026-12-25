//! The replicated shopping list.
//!
//! The list is flat: an item belongs to the closest group before it. Every
//! entry's place is a lexicographic fractional index (`position`), compared
//! bytewise, so a move rewrites one row and concurrent moves keep both.
//! Keys end with a tag unique to their entry, so the unique index never
//! refuses two devices placing entries into the same gap.
use rocky_sdk::{Affinity, Column, Failure, IndexColumn, IndexDefinition, Schema, Table};

pub const APPLICATION: &str = "shopme";
pub const ENTRIES: &str = "entries";
/// One row per installation: its node key and its signed contact URI.
pub const DEVICES: &str = "devices";
pub const MAX_TEXT_BYTES: usize = 1024;

pub fn schema() -> Result<Schema, Failure> {
    let entries = Table::replayed(ENTRIES)
        .column(Column::new("kind", Affinity::Text).required())
        .column(Column::new("text", Affinity::Text).required().default(""))
        // Unused: the app keeps the checked state on the device and never writes it. Kept so
        // databases created with it still match the schema.
        .column(
            Column::new("checked", Affinity::Integer)
                .required()
                .default(false),
        )
        .column(Column::new("position", Affinity::Text).required())
        .check("kind IN ('group', 'item')")
        .check("checked IN (0, 1)")
        .check(format!("length(text) <= {MAX_TEXT_BYTES}"))
        .check("length(position) > 0")
        .index(IndexDefinition {
            name: "entries_position".into(),
            columns: vec![IndexColumn {
                name: "position".into(),
                descending: false,
            }],
            unique: true,
            expressions: Vec::new(),
            predicate: None,
        });
    let devices = Table::replayed(DEVICES)
        .column(Column::new("node", Affinity::Text).required())
        .column(Column::new("contact", Affinity::Text).required())
        .check("length(node) = 64")
        .check("contact LIKE 'rocky://peer/%'")
        .index(IndexDefinition {
            name: "devices_node".into(),
            columns: vec![IndexColumn {
                name: "node".into(),
                descending: false,
            }],
            unique: true,
            expressions: Vec::new(),
            predicate: None,
        });
    Schema::builder(APPLICATION, 1)
        .table(entries)
        .table(devices)
        .build()
}
