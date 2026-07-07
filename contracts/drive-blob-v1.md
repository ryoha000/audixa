# Audixa Drive Blob v1

Audixa stores Google Drive assets as opaque encrypted blobs. This format is for
personal backup/sync storage where Google Drive must not receive plaintext audio,
cover images, or user-visible asset names.

## Drive layout

Drive may contain:

- `Audixa/v1/key.bin`
- `Audixa/v1/objects/<hex>/<hex>/audixa-object-<uuid>.adb`

Drive must not contain Work titles, Creator names, Track titles, provider IDs,
adult/general labels, original asset filenames, or plaintext media/cover bytes in
folder names, filenames, or object content.

`key.bin` is exactly 32 cryptographically random bytes. It is intentionally stored
beside the encrypted objects for this threat model; it is not an account compromise
or service-provider-compelled-disclosure control.

## Object format

All integer fields are unsigned big-endian.

```text
magic:      16 bytes  ASCII "AUDIXA-DBLOB-V1\n"
chunk*:     4 bytes   plaintext chunk length N
            12 bytes  AES-GCM nonce
            N+16 bytes AES-GCM ciphertext and authentication tag
```

Encryption algorithm: `AES-256-GCM`.

Chunk size: writers should use at most 1 MiB plaintext chunks.

Readers must fail visibly when:

- `key.bin` is missing or not exactly 32 bytes after account setup is expected.
- A blob has the magic header but any chunk is malformed or fails authentication.
- A chunk length is larger than the implementation maximum.

Readers may accept legacy non-blob Drive files only for migration from older
Audixa versions. New uploads must always use this blob format.
