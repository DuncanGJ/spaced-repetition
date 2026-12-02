# Anki's note model, on a schema that does not change

Decided 2026-12-01.

A **note** (note type plus field values) generates one or more **cards**, and each card carries
its own schedule. This is Anki's model. Notes store their fields as one string joined with the
unit separator `\u001f`, and their note type as a string id.

## Why the note model

Reversed and Cloze notes produce several cards from one thing the user wrote. With a flat card
table, editing a cloze sentence would orphan its cards or lose their schedules. With notes,
editing regenerates the cards and keeps the state of every card whose ordinal still exists.

## Why generic fields and a string type id

`buildDatabase()` in the SDK has no migration API of its own. Its `configure` lambda can reach
Room's `addMigrations`, but no tool has shipped a migration that way and
lightphone/light-sdk issue 227 is still open. A failed migration means lost schedules. So the
four tables (`decks`, `notes`, `cards`, `review_log`) are shaped to hold every planned feature
from the first release:

- A new note type is a new class registered under a new id. It needs no column.
- Multiple choice wrong answers are fields.
- `notes.guid` holds Anki's note GUID so re-import can skip notes already present, and so a
  future export can write it back.
- `review_log` records every answer. Daily limits and statistics read it.

Settings live in DataStore, not in the database, and are read through `settingsFor(deckId)`.
It returns one global set today. Per-deck settings can be added behind that function.

## Decks

A deck's hierarchy is derived from its `::`-separated name. There is no parent id, which matches
Anki's format and makes import a copy of the name.
