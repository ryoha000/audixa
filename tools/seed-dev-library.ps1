param(
    [switch]$Restore,
    [switch]$SkipCopy,
    [string]$BackupName = ".dev-library-backup"
)

$ErrorActionPreference = "Stop"

$repoRoot = Resolve-Path "$PSScriptRoot\.."
$localAudioRoot = Join-Path $repoRoot "local\dev-audio"
$androidAssetsRoot = Join-Path $repoRoot "local\android-mock-assets"
$androidCatalogRoot = Join-Path $androidAssetsRoot "mock-catalog"
$androidWorksRoot = Join-Path $androidCatalogRoot "works"
$androidAudioRoot = Join-Path $androidAssetsRoot "audio"

$audioExtensions = @(".wav", ".flac", ".opus", ".ogg", ".mp3", ".m4a")
$generatedAt = "2026-06-01T00:00:00+09:00"

$sourceReleases = @(
    [ordered]@{
        Id = "release_dev_lemonade_jam"
        WorkId = "work_dev_lemonade_jam"
        LocalName = "lemonade-jam"
        SourcePath = "C:\Users\ryoha\Music\iTunes\iTunes Media\Music\ライムライト・レモネードジャム (御園紗々, 天季ひより, 虎瀬がお, しましま\レモネードジャム"
        WorkTitle = "レモネードジャム"
        ReleaseTitle = "レモネードジャム"
        CreatorId = "creator_dev_limelight_lemonade_jam"
        CreatorName = "ライムライト・レモネードジャム"
        Tags = @("dev-mock", "music", "local-import")
        ReleaseYear = $null
        ReleasedAt = $null
        ImportedAt = "2026-06-01T00:00:00+09:00"
    },
    [ordered]@{
        Id = "release_dev_kessoku_band"
        WorkId = "work_dev_kessoku_band"
        LocalName = "kessoku-band"
        SourcePath = "E:\Users\ryoha\Music\iTunes\iTunes Media\Music\結束バンド (青山吉能, 鈴代紗弓, 水野朔, 長谷川育美)\結束バンド"
        WorkTitle = "結束バンド"
        ReleaseTitle = "結束バンド"
        CreatorId = "creator_dev_kessoku_band"
        CreatorName = "結束バンド"
        Tags = @("dev-mock", "music", "local-import", "anime")
        ReleaseYear = 2022
        ReleasedAt = "2022-12-28"
        ImportedAt = "2026-05-31T00:00:00+09:00"
    }
)

$normalRoot = Join-Path $env:LOCALAPPDATA "Audixa"
$packageAudixaRoots = @(
    Get-ChildItem -LiteralPath (Join-Path $env:LOCALAPPDATA "Packages") -Directory -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -like "F7833F36-496F-4586-A284-D684D5C1C314_*" } |
        ForEach-Object { Join-Path $_.FullName "LocalCache\Local\Audixa" }
)
$targetRoots = @($normalRoot) + $packageAudixaRoots
$targetRoots = $targetRoots | Select-Object -Unique

function Clear-DirectoryContents {
    param([string]$Path)

    if (-not (Test-Path -LiteralPath $Path)) {
        New-Item -ItemType Directory -Force -Path $Path | Out-Null
        return
    }

    $resolvedPath = (Resolve-Path -LiteralPath $Path).Path
    $resolvedLocal = (Resolve-Path -LiteralPath (Join-Path $repoRoot "local")).Path
    if (-not $resolvedPath.StartsWith($resolvedLocal, [StringComparison]::OrdinalIgnoreCase)) {
        throw "Refusing to clear a directory outside repo local/: $resolvedPath"
    }

    Get-ChildItem -LiteralPath $Path -Force | Remove-Item -Recurse -Force
}

function Copy-MockSources {
    foreach ($release in $sourceReleases) {
        if (-not (Test-Path -LiteralPath $release.SourcePath)) {
            throw "Source audio folder not found: $($release.SourcePath)"
        }

        $destination = Join-Path $localAudioRoot $release.LocalName
        Clear-DirectoryContents -Path $destination
        Get-ChildItem -LiteralPath $release.SourcePath -Force |
            Copy-Item -Destination $destination -Recurse -Force
    }
}

function Get-AudioFiles {
    param([object]$Release)

    $path = Join-Path $localAudioRoot $Release.LocalName
    if (-not (Test-Path -LiteralPath $path)) {
        throw "Local mock audio folder is missing. Run this script without -SkipCopy first: $path"
    }

    @(Get-ChildItem -LiteralPath $path -File -Recurse |
        Where-Object { $audioExtensions -contains $_.Extension.ToLowerInvariant() } |
        Sort-Object FullName)
}

function Get-TrackNumber {
    param([string]$Name, [int]$Fallback)

    if ($Name -match "^(\d+)") {
        return [int]$Matches[1]
    }

    return $Fallback
}

function Get-TrackTitle {
    param([string]$Name)

    [System.IO.Path]::GetFileNameWithoutExtension($Name) -replace "^\d+\s*[-._]?\s*", ""
}

function Get-MimeType {
    param([string]$Path)

    switch ([System.IO.Path]::GetExtension($Path).ToLowerInvariant()) {
        ".flac" { "audio/flac"; break }
        ".opus" { "audio/ogg"; break }
        ".ogg" { "audio/ogg"; break }
        ".mp3" { "audio/mpeg"; break }
        ".m4a" { "audio/mp4"; break }
        ".wav" { "audio/wav"; break }
        default { "application/octet-stream"; break }
    }
}

function Extract-CoverImage {
    param(
        [System.IO.FileInfo[]]$AudioFiles,
        [string]$DestinationPath
    )

    $ffmpegCommand = Get-Command ffmpeg -ErrorAction SilentlyContinue
    if (-not $ffmpegCommand -or $AudioFiles.Count -eq 0) {
        return $null
    }

    $ffprobeCommand = Get-Command ffprobe -ErrorAction SilentlyContinue
    if ($ffprobeCommand) {
        $videoStream = & $ffprobeCommand.Source -v error -select_streams v:0 -show_entries stream=index -of "csv=p=0" $AudioFiles[0].FullName 2>$null
        if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace($videoStream)) {
            return $null
        }
    }

    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $DestinationPath) | Out-Null
    Remove-Item -LiteralPath $DestinationPath -Force -ErrorAction SilentlyContinue

    & $ffmpegCommand.Source -y -loglevel error -i $AudioFiles[0].FullName -map "0:v:0?" -frames:v 1 -update 1 $DestinationPath
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path -LiteralPath $DestinationPath)) {
        Remove-Item -LiteralPath $DestinationPath -Force -ErrorAction SilentlyContinue
        return $null
    }

    return (Get-Item -LiteralPath $DestinationPath).FullName
}

function Get-DurationMs {
    param([string]$Path)

    $ffprobeCommand = Get-Command ffprobe -ErrorAction SilentlyContinue
    $ffprobe = if ($ffprobeCommand) { $ffprobeCommand.Source } else { $null }
    if (-not $ffprobe) {
        return 0
    }

    $raw = & $ffprobe -v error -show_entries format=duration -of "default=noprint_wrappers=1:nokey=1" $Path 2>$null
    if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace($raw)) {
        return 0
    }

    $seconds = 0.0
    if ([double]::TryParse($raw.Trim(), [System.Globalization.NumberStyles]::Float, [System.Globalization.CultureInfo]::InvariantCulture, [ref]$seconds)) {
        return [int64][Math]::Round($seconds * 1000)
    }

    return 0
}

function ConvertTo-JsonFile {
    param(
        [object]$InputObject,
        [string]$Path
    )

    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $Path) | Out-Null
    $json = $InputObject | ConvertTo-Json -Depth 20
    [System.IO.File]::WriteAllText($Path, $json, [System.Text.UTF8Encoding]::new($false))
}

function New-MockCatalog {
    Clear-DirectoryContents -Path $androidAssetsRoot
    New-Item -ItemType Directory -Force -Path $androidWorksRoot, $androidAudioRoot | Out-Null

    $desktopReleases = @()
    $manifestWorks = @()

    foreach ($release in $sourceReleases) {
        $files = Get-AudioFiles -Release $release
        if ($files.Count -eq 0) {
            throw "No audio files found for $($release.ReleaseTitle)."
        }

        $coverPath = Extract-CoverImage `
            -AudioFiles $files `
            -DestinationPath (Join-Path (Join-Path $localAudioRoot $release.LocalName) "cover.jpg")
        $assetIndex = 1
        $desktopTracks = @()
        $workTracks = @()
        $workAssets = @()
        $workAudioDir = Join-Path $androidAudioRoot $release.WorkId
        New-Item -ItemType Directory -Force -Path $workAudioDir | Out-Null

        if ($coverPath) {
            $coverAssetId = "asset_$($release.Id)_cover"
            $coverStorageKey = "covers/$($release.WorkId)/front.jpg"
            $coverDestination = Join-Path $androidAssetsRoot $coverStorageKey
            New-Item -ItemType Directory -Force -Path (Split-Path -Parent $coverDestination) | Out-Null
            Copy-Item -LiteralPath $coverPath -Destination $coverDestination -Force
            $coverFile = Get-Item -LiteralPath $coverPath
            $workAssets += [ordered]@{
                id = $coverAssetId
                kind = "cover_image"
                storageKey = $coverStorageKey
                sha256 = (Get-FileHash -LiteralPath $coverPath -Algorithm SHA256).Hash.ToLowerInvariant()
                mimeType = "image/jpeg"
                byteLength = $coverFile.Length
            }
        }

        foreach ($file in $files) {
            $trackNumber = Get-TrackNumber -Name $file.Name -Fallback $assetIndex
            $title = Get-TrackTitle -Name $file.Name
            $durationMs = Get-DurationMs -Path $file.FullName
            $assetId = "asset_$($release.Id)_$($trackNumber.ToString("000"))_audio"
            $trackId = "track_$($release.Id)_$($trackNumber.ToString("000"))"
            $androidFileName = "$($trackNumber.ToString("000"))-$($file.Name)"
            $storageKey = "audio/$($release.WorkId)/$androidFileName"
            $androidDestination = Join-Path $androidAudioRoot (Join-Path $release.WorkId $androidFileName)

            Copy-Item -LiteralPath $file.FullName -Destination $androidDestination -Force

            $desktopTracks += [ordered]@{
                id = $trackId
                discNumber = 1
                trackNumber = $trackNumber
                title = $title
                creatorName = $release.CreatorName
                description = ""
                searchAliases = @()
                durationSeconds = [int][Math]::Round($durationMs / 1000)
                assetPath = $file.FullName
                isFavorite = $false
                playCount = 0
                skipCount = 0
                playbackPositionSeconds = 0
                playbackHistory = @()
                bookmarks = @()
                memos = @()
            }

            $workTracks += [ordered]@{
                id = $trackId
                index = $trackNumber
                title = $title
                durationMs = $durationMs
                audioAssetId = $assetId
                spokenLanguage = $null
                contentTags = @("music")
            }

            $workAssets += [ordered]@{
                id = $assetId
                kind = "audio"
                storageKey = $storageKey
                sha256 = (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
                mimeType = Get-MimeType -Path $file.FullName
                byteLength = $file.Length
            }

            $assetIndex++
        }

        $desktopReleases += [ordered]@{
            id = $release.Id
            workTitle = $release.WorkTitle
            workKind = "music"
            releaseTitle = $release.ReleaseTitle
            creatorName = $release.CreatorName
            description = "Development mock release generated from local audio files."
            searchAliases = @()
            creators = @(
                [ordered]@{
                    id = $release.CreatorId
                    name = $release.CreatorName
                    roles = @("performer")
                }
            )
            tags = $release.Tags
            assets = @()
            releaseKind = "file_import"
            genre = "Music"
            releaseYear = $release.ReleaseYear
            importedAt = $release.ImportedAt
            sourceDrive = "Development mock"
            coverAssetPath = $coverPath
            tracks = $desktopTracks
            isFavorite = $false
            playCount = 0
            skipCount = 0
            playbackPositionSeconds = 0
            playbackHistory = @()
            bookmarks = @()
            memos = @()
        }

        $workJson = [ordered]@{
            id = $release.WorkId
            title = $release.WorkTitle
            originalTitle = $null
            kind = "music"
            description = "Development mock Work generated from local audio files."
            creators = @(
                [ordered]@{
                    id = $release.CreatorId
                    name = $release.CreatorName
                    roles = @("performer")
                }
            )
            releases = @(
                [ordered]@{
                    id = $release.Id
                    source = "file_import"
                    mediaType = "local_files"
                    catalogId = $null
                    releasedAt = $release.ReleasedAt
                    tracks = $workTracks
                    assets = $workAssets
                }
            )
            tags = $release.Tags
            createdAt = $release.ImportedAt
            updatedAt = $generatedAt
        }

        $workPath = Join-Path $androidWorksRoot "$($release.WorkId).json"
        ConvertTo-JsonFile -InputObject $workJson -Path $workPath

        $manifestWorks += [ordered]@{
            id = $release.WorkId
            path = "catalog/works/$($release.WorkId).json"
            sha256 = (Get-FileHash -LiteralPath $workPath -Algorithm SHA256).Hash.ToLowerInvariant()
            updatedAt = $generatedAt
        }
    }

    $manifest = [ordered]@{
        schemaVersion = 1
        libraryId = "library_audixa_dev_mock"
        generatedAt = $generatedAt
        works = $manifestWorks
    }
    ConvertTo-JsonFile -InputObject $manifest -Path (Join-Path $androidCatalogRoot "manifest.json")

    return $desktopReleases
}

function Restore-Root {
    param([string]$Root)

    $backupRoot = Join-Path $Root $BackupName
    $libraryPath = Join-Path $Root "library.json"
    $backupLibraryPath = Join-Path $backupRoot "library.json.bak"
    $missingMarkerPath = Join-Path $backupRoot "library.missing"

    foreach ($release in $sourceReleases) {
        $releaseRoot = Join-Path (Join-Path $Root "Releases") $release.Id
        Remove-Item -LiteralPath $releaseRoot -Recurse -Force -ErrorAction SilentlyContinue
    }

    if (Test-Path -LiteralPath $backupLibraryPath) {
        New-Item -ItemType Directory -Force -Path $Root | Out-Null
        Copy-Item -LiteralPath $backupLibraryPath -Destination $libraryPath -Force
        Remove-Item -LiteralPath $backupLibraryPath -Force
    }
    elseif (Test-Path -LiteralPath $missingMarkerPath) {
        Remove-Item -LiteralPath $libraryPath -Force -ErrorAction SilentlyContinue
        Remove-Item -LiteralPath $missingMarkerPath -Force
    }

    if (Test-Path -LiteralPath $backupRoot) {
        $remaining = @(Get-ChildItem -LiteralPath $backupRoot -Force -ErrorAction SilentlyContinue)
        if ($remaining.Count -eq 0) {
            Remove-Item -LiteralPath $backupRoot -Force
        }
    }
}

function Seed-Root {
    param(
        [string]$Root,
        [object[]]$DesktopReleases
    )

    $releasesRoot = Join-Path $Root "Releases"
    $backupRoot = Join-Path $Root $BackupName
    $libraryPath = Join-Path $Root "library.json"
    $backupLibraryPath = Join-Path $backupRoot "library.json.bak"

    New-Item -ItemType Directory -Force -Path $Root, $releasesRoot, $backupRoot | Out-Null

    if ((Test-Path -LiteralPath $libraryPath) -and -not (Test-Path -LiteralPath $backupLibraryPath)) {
        Copy-Item -LiteralPath $libraryPath -Destination $backupLibraryPath -Force
    }
    elseif (-not (Test-Path -LiteralPath $libraryPath)) {
        New-Item -ItemType File -Force -Path (Join-Path $backupRoot "library.missing") | Out-Null
    }

    ConvertTo-JsonFile -InputObject $DesktopReleases -Path $libraryPath

    [pscustomobject]@{
        Root = $Root
        LibraryPath = $libraryPath
    }
}

if ($Restore) {
    foreach ($root in $targetRoots) {
        Restore-Root -Root $root
    }

    [pscustomobject]@{
        Status = "Restored"
        Roots = $targetRoots.Count
    }
    return
}

if (-not $SkipCopy) {
    Copy-MockSources
}

$desktopReleases = New-MockCatalog
$seeded = foreach ($root in $targetRoots) {
    Seed-Root -Root $root -DesktopReleases $desktopReleases
}

[pscustomobject]@{
    Status = "Seeded"
    Roots = $seeded.Count
    LibraryPaths = ($seeded.LibraryPath -join "; ")
    LocalAudioRoot = $localAudioRoot
    AndroidAssetsRoot = $androidAssetsRoot
}
