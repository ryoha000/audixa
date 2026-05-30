# Domain Model

Audixa is audio-first. It should not assume every import is a music album.

## Core terms

- Work: the intellectual or creative work, such as a story reading, drama CD, ASMR work, audiobook, or music album.
- Release: a concrete publication of a work, such as a CD pressing, DLsite purchase, DMM purchase, or local file import.
- Track: an ordered playable unit in a release.
- Creator: a person, circle, label, narrator, voice actor, composer, publisher, or other contributor.
- Asset: a stored file, such as FLAC audio, cover art, booklet image, cue sheet, or metadata blob.
- Tag: user or machine-generated classification used for search and filtering.

## Design notes

Avoid hard-coding album, artist, and song as top-level concepts. They are useful projections for music releases, but work, release, track, creator, and asset are more flexible for spoken audio and store imports.
