# No `anki21b` import until Light allowlists a zstd library

Decided 2026-12-01.

Current Anki exports `.apkg` files with a zstd-compressed collection (`collection.anki21b`)
unless "Support older Anki versions" is ticked. No zstd library is on the SDK dependency
allowlist. We do not write our own decoder and we do not reach one through a transitive
dependency. We ask Light to allowlist one.

## Until then

An `anki21b` file is refused with this message: re-export from Anki with "Support older Anki
versions" ticked. Files in the `anki2` and `anki21` formats import normally.

## Why

Light decides what runs on the device. A library on the allowlist is reviewed once and is then
available to every tool author. A private decoder would be several hundred lines of
security-sensitive parsing that only this tool benefits from.

## The request

`com.github.luben:zstd-jni` is the usual zstd binding on Android and is published to Maven
Central as an AAR. Light's contribution rules ask that issues be written by a person, so the
request is filed by the repo owner in their own words. Notes for it are in
`docs/zstd-allowlist-request-notes.md`.

## When it lands

Support is one new reader class behind the existing collection-reader interface.
