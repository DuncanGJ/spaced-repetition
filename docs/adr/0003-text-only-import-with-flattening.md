# Import is text only, and custom templates are flattened

Decided 2026-12-01.

Import accepts `.apkg` and `.colpkg` (collection formats `anki2` and `anki21`), Anki's plain-text
export, and our own tab-separated format. Other formats wait until users ask for them.

## Rules

- Text only. HTML is stripped. Images and audio are dropped.
- Every imported card starts as New. Review history is not imported.
- A note whose Anki note type matches a standard one maps to ours and stays fully editable:
  Basic, Basic (and reversed), Cloze, and Basic (type in the answer).
- Any other note is **flattened**: each of its Anki cards becomes an independent Basic note
  holding the rendered front and back text.
- Anki's note GUID is kept. Re-importing a file skips notes already present. It never
  overwrites, so local edits and schedules survive.
- Nothing is written until the user accepts the **import summary**, which counts what will be
  imported and what will be lost.

## Why

Shared decks often use note types with many fields and bespoke templates. Supporting them as
editable notes needs Anki's template engine and a general field editor, which is most of Anki.
Flattening keeps every such card studyable for the cost of a text renderer.

Media has no good place on a monochrome, text-first screen, and the summary tells the user which
cards lost something before they commit.

## Our tab-separated format

A header row names the columns: `deck`, `type`, `front`, `back`, `wrong1` to `wrong5`. A missing
`type` means Basic, so the same parser reads Anki's plain-text export.

## Import source

Files arrive through the Tool Manager into `files/shared/`. The phone has no file picker and the
SDK blocks the Android APIs one would need. The file source sits behind one interface so a
future platform picker is a new class.
