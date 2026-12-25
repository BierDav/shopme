//! The replicated shopping list.
//!
//! The list is flat: an item belongs to the closest group before it. Every
//! entry's place is a lexicographic fractional index (`position`), compared
//! bytewise, so a move rewrites one row and concurrent moves keep both.
//! Keys end with a tag unique to their entry, so the unique index never
//! refuses two devices placing entries into the same gap.
use rocky_sdk::{Affinity, Column, Error, Index, Schema, Table};

pub const APPLICATION: &str = "shopme";
pub const ENTRIES: &str = "entries";
pub const MAX_TEXT_BYTES: usize = 1024;

pub fn schema() -> Result<Schema, Error> {
    let entries = Table::replayed(ENTRIES)
        .column(Column::new("kind", Affinity::Text).required())
        .column(Column::new("text", Affinity::Text).required().default(""))
        .column(Column::new("position", Affinity::Text).required())
        .check("kind IN ('group', 'item')")
        .check(format!("length(text) <= {MAX_TEXT_BYTES}"))
        .check("length(position) > 0")
        .index(Index::new("entries_position", ["position"]).unique());
    Schema::builder(APPLICATION, 1).table(entries).build()
}
