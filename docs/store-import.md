# DMM/DLsite Store Import

Audixa store import uses a local Playwright browser profile for each provider.
Credentials, cookies, downloaded files, and sanitized DOM snapshots stay under
`local/store-browser/` by default, which is ignored by git.

Store downloads can be very large. Keep them off the system SSD by setting
Audixa data roots before launching the desktop app or store browser:

```powershell
[Environment]::SetEnvironmentVariable("AUDIXA_DATA_ROOT", "G:\Audixa\library", "User")
[Environment]::SetEnvironmentVariable("AUDIXA_STORE_BROWSER_ROOT", "G:\Audixa\store-browser", "User")
```

## Login Setup

Open the dedicated browser and log in manually:

```powershell
powershell -ExecutionPolicy Bypass -File tools\store-browser.ps1 -Command login -Provider dlsite
powershell -ExecutionPolicy Bypass -File tools\store-browser.ps1 -Command login -Provider dmm
```

The browser blocks images, audio, video, and fonts by default. If a provider
login fails because its verification flow needs those resources, run the login
browser with media allowed:

```powershell
powershell -ExecutionPolicy Bypass -File tools\store-browser.ps1 -Command login -Provider dlsite -AllowMedia
powershell -ExecutionPolicy Bypass -File tools\store-browser.ps1 -Command login -Provider dmm -AllowMedia
```

Use `-AllowMedia` only for manual login/setup. DOM snapshots and automation
should keep media blocking enabled unless a specific provider flow requires an
exception. Enter passwords, 2FA codes, age checks, or CAPTCHA responses only in
the browser window. Do not paste credentials, cookies, tokens, or screenshots
into Codex.

After logging in, confirm that the purchased/download pages open normally, then
close the browser window. The session is kept in:

- `local/store-browser/dlsite/profile`
- `local/store-browser/dmm/profile`

Downloads are kept in:

- `local/store-browser/dlsite/downloads`
- `local/store-browser/dmm/downloads`

## Sanitized DOM Snapshots

Use snapshots when provider DOM structure needs to be inspected:

```powershell
powershell -ExecutionPolicy Bypass -File tools\store-browser.ps1 -Command snapshot -Provider dlsite -Url "https://example.invalid/"
powershell -ExecutionPolicy Bypass -File tools\store-browser.ps1 -Command snapshot -Provider dmm -Url "https://example.invalid/"
```

Snapshots redact long/free-form text and sensitive attributes. They keep
selectors, structural attributes, normalized URLs without query strings, and
short safe labels such as login/download/navigation terms.

## IndexedDB Inspection

DLsite Play uses a virtualized library UI. Prefer inspecting local IndexedDB
state over repeated scrolling:

```powershell
powershell -ExecutionPolicy Bypass -File tools\store-browser.ps1 -Command inspect-idb -Provider dlsite -Url "https://play.dlsite.com/library"
```

The command waits at least one second between page load phases and writes only a
sanitized schema/sample snapshot under `local/store-browser/dlsite/snapshots/`.
Use the resulting structure to build parsers and audio-only filters without
repeated page access.

To identify audio-only filters without reading titles or descriptions:

```powershell
powershell -ExecutionPolicy Bypass -File tools\store-browser.ps1 -Command summarize-purchases -Provider dlsite -Url "https://play.dlsite.com/library"
```

This stores aggregate counts by `work_type`, `file_type`, `site_id`,
`work_category`, and viewer fields. It does not export titles, descriptions,
creator names, or image data.

Export audio purchases for Audixa import:

```powershell
powershell -ExecutionPolicy Bypass -File tools\store-browser.ps1 -Command export-audio -Provider dlsite -Url "https://play.dlsite.com/library"
```

The export is written to `local/store-browser/dlsite/exports/audio-works.json`.
It includes only purchases matching `work_category=music`, `app_type=sound`,
`work_type=SOU|MUS`, and `downloadable=true`.

Download exported audio purchases:

```powershell
powershell -ExecutionPolicy Bypass -File tools\store-browser.ps1 -Command download-audio -Provider dlsite -Url "https://play.dlsite.com/library"
```

For a single-work smoke test:

```powershell
powershell -ExecutionPolicy Bypass -File tools\store-browser.ps1 -Command download-audio -Provider dlsite -Url "https://play.dlsite.com/library" -Limit 1
```

Downloads are saved by external work ID under
`local/store-browser/dlsite/downloads/<RJ-or-VJ-id>/`. Existing completed files
are skipped unless `-Force` is passed.

After downloads finish, open the desktop app and press `DMM/DLsite`. Audixa uses
the deterministic work key `work_dlsite_<external-id>` to avoid duplicates. If a
matching download directory exists and the Work has no Tracks yet, zip files are
scanned for audio entries only, copied into the Work asset directory, and added
as Tracks with deterministic IDs such as `track_dlsite_RJ123456_001`.

The desktop `DMM/DLsite` button can also run the same workflow directly:

- `候補更新・ダウンロード・取り込み`: refreshes IndexedDB audio candidates,
  downloads missing audio purchases, then imports metadata and Tracks.
- `取り込みのみ`: imports from the current local export/download folders without
  hitting DLsite.

The dialog includes an optional maximum download count. Leave it blank to
download all missing audio candidates. Existing completed downloads are skipped
unless the re-download checkbox is enabled.

## DMM/FANZA Notes

DMM/FANZA uses a separate local profile:

- `local/store-browser/dmm/profile`
- `local/store-browser/dmm/downloads`
- `local/store-browser/dmm/exports`

The login launcher opens `https://www.dmm.co.jp/dc/-/mylibrary/` so the browser
can complete account, age, and library checks in the same profile. After manual
login, verify that the purchased library is visible in that browser, then close
the browser window before running inspection or the desktop workflow. The profile
cannot be used by Playwright while the login browser is still open.

DMM/FANZA purchase discovery uses the purchased library API at
`/dc/doujin/api/mylibraries/` with `genre=voice`, not IndexedDB. The browser
tool waits at least one second between paged API requests and exports one Work
per `productId` so duplicate checks are deterministic:

```powershell
powershell -ExecutionPolicy Bypass -File tools\store-browser.ps1 -Command summarize-purchases -Provider dmm -Url "https://www.dmm.co.jp/dc/-/mylibrary/"
powershell -ExecutionPolicy Bypass -File tools\store-browser.ps1 -Command export-audio -Provider dmm -Url "https://www.dmm.co.jp/dc/-/mylibrary/"
powershell -ExecutionPolicy Bypass -File tools\store-browser.ps1 -Command download-audio -Provider dmm -Url "https://www.dmm.co.jp/dc/-/mylibrary/" -Limit 1
```

Downloads are saved under `local/store-browser/dmm/downloads/<product-id>/`.
The desktop `DMM/DLsite` dialog can run the same DMM flow from the UI: choose
`DMM/FANZA`, then use `候補更新・ダウンロード・取り込み`.
