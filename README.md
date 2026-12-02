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

TODO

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
