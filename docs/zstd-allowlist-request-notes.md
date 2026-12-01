# Notes for the zstd allowlist request

These are facts to draw on, not text to paste. Light's `CONTRIBUTING.md` asks that issues come
from a person in their own words. File it at https://github.com/lightphone/light-sdk/issues as
a feature request.

## Precedent

- Issue 40 added `io.github.david-allison:anki-android-backend`.
- Issue 273 added Trixnity. Both were allowlist requests for one tool's use case.

## What to ask for

- `com.github.luben:zstd-jni` on the plugin's `allowed-dependencies.txt`, so the builder also
  approves its native libraries.
- It is on Maven Central. Android uses the AAR: `com.github.luben:zstd-jni:<version>@aar`.
- Check https://repo1.maven.org/maven2/com/github/luben/zstd-jni/ for the current version
  before filing.
- Licence: BSD 2-Clause, as stated in the project's repository. Confirm on the day.

## Why it helps more than one tool

- Anki's current `.apkg` export is zstd-compressed. Any flash-card tool that reads Anki files
  needs a decoder.
- zstd is a general format: package archives, map tiles, and data dumps use it. Decompression
  is offline and needs no permission.

## What this tool does without it

It refuses `anki21b` files and tells the user to re-export with "Support older Anki versions".

## Open question worth asking in the issue

Whether Light would rather expose decompression through the SDK than allowlist a native
library.
