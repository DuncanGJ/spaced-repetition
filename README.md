# Spaced Repetition

A flash card tool for the Light Phone III. It schedules reviews as Anki does and reads Anki decks.

**Status: in development, not released.**

## Features

- [ ] Anki's SM-2 scheduling with default settings.
- [ ] Decks and subdecks.
- [ ] Cards created and edited on the phone.
- [ ] Five card types: Basic, Reversed, Cloze, Typed, Multiple choice.
- [ ] Import of Anki decks (`.apkg`, `.colpkg`) and tab-separated text.
- [ ] Statistics and settings.

Imported cards are text only. Images and audio are dropped, and import lists what will be lost
before saving.

## Install

TODO

## Import a deck

1. In Anki on a computer, export the deck as `.apkg` with **Support older Anki versions** ticked.
2. Upload the file to this tool with the Tool Manager.
3. On the phone, open **Import** and choose the file. A summary lists what will be added and what
   will be lost. Nothing is saved until you choose **IMPORT**.

Importing the same file again adds only notes that are not already there. Review history and
scheduling are not imported: every card starts as new.

Cards that ask for a typed answer in Anki become Typed cards here.

### Text files

The tool also reads `.txt` and `.tsv` files:

- Anki's **Notes in Plain Text** export, with its `#` header lines.
- A plain tab-separated file of front and back, one card per row.
- This tool's own tab-separated format, which starts with a `deck`, `type` header row. Each row
  names a deck (`Parent::Child` for a subdeck) and a type, then the type's fields in order:

  | Type | Fields |
  |---|---|
  | `basic` (or blank) | front, back |
  | `reversed` | front, back |
  | `cloze` | text with `{{c1::word}}` marks, extra |
  | `typed` | front, answer, extra |
  | `choice` | question, correct answer, one to five wrong answers |

A row without a deck goes into a deck named after the file.

## Build

This repo is a copy of [light-sdk](https://github.com/lightphone/light-sdk), kept in step with
upstream. The tool's code is in `tool/`.

```
./gradlew :tool:assembleDebug :tool:testDebugUnitTest
```

To install on a phone or emulator, see [sideloading](docs/sideloading/README.md).

## Design

- [CONTEXT.md](CONTEXT.md): the project's terms.
- [docs/adr/](docs/adr/): decisions that would be costly to reverse.

## Licence

MIT. See [LICENSE](LICENSE).
