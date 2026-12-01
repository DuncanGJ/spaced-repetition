# Context: Spaced Repetition

A Light Phone III **Tool** for studying flash cards with Anki's SM-2 scheduling. It imports Anki
decks, lets you write and edit cards on the phone, and adds two answer styles Anki lacks.

This is a glossary, not a spec. Decisions that would be costly to reverse live in `docs/adr/`.

## Glossary

### Tool
An app built with `light-sdk` in the `tool/` module. It compiles against `:sdk:client` and is
limited by the plugin's allowlists for dependencies, permissions, and Android APIs.

### Deck
A named collection of [[Note]]s. The name is a full path with `::` separators, as in Anki:
`Languages::French` is a **subdeck** of `Languages`. The hierarchy is derived from names; a deck
has no parent id. Studying a deck includes every deck below it.

### Note
What the user writes or imports: a [[Note type]] plus its field values. A note is the unit of
editing. A note is never scheduled itself.

### Note type
The rule that turns a note's fields into [[Card]]s. There are five: **Basic** (one card),
**Reversed** (two cards, each direction), **Cloze** (one card per `{{c1::…}}` deletion),
**Typed** (one card, answered by typing), and **Multiple choice** (one card, one correct and one
to five wrong answers). Each is its own class behind one small interface.

### Card
One question-and-answer pair generated from a [[Note]], with its own [[Card state]]. A card is
the unit of scheduling. Editing a note regenerates its cards and keeps the state of every card
that still exists.

### Card state
Where a card is in the schedule: **New**, **Learning** (stepping through short delays),
**Review** (an interval in days and an ease), or **Relearning** (after a lapse).

### Rating
The answer given to a card: Again, Hard, Good, or Easy. Basic, Reversed, and Cloze cards are
rated by the user. Typed and Multiple choice cards rate themselves: correct is Good, wrong is
Again.

### Scheduler
The pure function that maps a card state and a rating to the next card state. It follows Anki's
legacy SM-2 scheduler with Anki's default settings.

### Study queue
The order in which due cards are shown for a deck: learning cards that are due, then reviews,
then new cards, each within the daily limits of the deck that was opened.

### Import source
Where import files come from. Today the only one is the **Tool Manager**: the user uploads a
file from a computer's browser and it lands in the tool's `files/shared/` directory. The phone
has no file picker.

### Import summary
The screen shown after a file is parsed and before anything is written. It counts what will be
imported and what will be lost (media removed, formatting stripped, custom templates flattened).

### Flattening
What import does to a note whose Anki note type matches none of ours: each of its Anki cards
becomes an independent Basic note holding the rendered front and back text.
