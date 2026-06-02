# Domain Model

Audixa is audio-first. It should not assume every import is a music album.

## Core terms

- Work: the intellectual or creative work, such as a story reading, drama CD, ASMR work, audiobook, or music album.
- Track: an ordered playable unit in a work.
- Creator: a person, circle, label, narrator, voice actor, composer, publisher, or other contributor.
- Asset: a stored file, such as FLAC audio, cover art, booklet image, cue sheet, or metadata blob.
- Tag: user or machine-generated classification used for search and filtering.

## Design notes

Avoid hard-coding album, artist, and song as top-level concepts. They are useful projections for music and store metadata, but work, track, creator, and asset are more flexible for spoken audio and store imports. External metadata providers may still use terms such as release; Audixa normalizes those inputs into works.
