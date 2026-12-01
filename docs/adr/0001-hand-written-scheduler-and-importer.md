# Hand-written SM-2 scheduler and importer, not Anki's backend

Decided 2026-12-01.

Anki's official Rust backend (`io.github.david-allison:anki-android-backend`) is on the SDK
dependency allowlist and would give Anki's exact scheduler and importer. We do not use it. The
scheduler and the `.apkg` reader are written in Kotlin in this repo.

## Why

- The backend owns the data. Cards live in an Anki collection file, and our Typed and Multiple
  choice note types have no place in it.
- It makes the tool AGPL-3.0 and adds native libraries for every ABI.
- Its API is the protobuf surface AnkiDroid uses internally, with no documentation for other
  callers.
- No shipped tool had proven it passes Light's production build when this was decided.
- The scheduler is a small pure function. Owning it costs a few hundred lines and gives unit
  tests with exact expected values.

## What we give up

- FSRS. Only Anki's legacy SM-2 scheduler is implemented.
- Bit-for-bit agreement with Anki. The scheduler follows Anki's documented behaviour and default
  settings. It is tested against worked examples, not against Anki's own code.
- Anki's template engine. Import renders text only (see ADR 0003).

## When to revisit

If users need FSRS, or review history that round-trips with Anki desktop, the backend becomes
the cheaper path and this decision should be reopened.
