param(
    [switch]$Restore
)

$ErrorActionPreference = "Stop"

$repoRoot = Resolve-Path "$PSScriptRoot\.."
$normalRoot = Join-Path $env:LOCALAPPDATA "Audixa"
$packageAudixaRoots = @(
    Get-ChildItem -LiteralPath (Join-Path $env:LOCALAPPDATA "Packages") -Directory -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -like "F7833F36-496F-4586-A284-D684D5C1C314_*" } |
        ForEach-Object { Join-Path $_.FullName "LocalCache\Local\Audixa" }
)
$targetRoots = @($normalRoot) + $packageAudixaRoots
$targetRoots = $targetRoots | Select-Object -Unique

function New-FixtureWav {
    param([string]$Path)

    Add-Type -AssemblyName System
    $sampleRate = 44100
    $durationSeconds = 20
    $frequency = 440
    $sampleCount = $sampleRate * $durationSeconds
    $dataSize = $sampleCount * 2
    $fileSizeMinus8 = 36 + $dataSize

    $stream = [System.IO.File]::Create($Path)
    try {
        $writer = [System.IO.BinaryWriter]::new($stream, [System.Text.Encoding]::ASCII, $true)
        try {
            $writer.Write([System.Text.Encoding]::ASCII.GetBytes("RIFF"))
            $writer.Write([int]$fileSizeMinus8)
            $writer.Write([System.Text.Encoding]::ASCII.GetBytes("WAVE"))
            $writer.Write([System.Text.Encoding]::ASCII.GetBytes("fmt "))
            $writer.Write([int]16)
            $writer.Write([int16]1)
            $writer.Write([int16]1)
            $writer.Write([int]$sampleRate)
            $writer.Write([int]($sampleRate * 2))
            $writer.Write([int16]2)
            $writer.Write([int16]16)
            $writer.Write([System.Text.Encoding]::ASCII.GetBytes("data"))
            $writer.Write([int]$dataSize)

            for ($i = 0; $i -lt $sampleCount; $i++) {
                $sample = [int16]([Math]::Sin((2 * [Math]::PI * $frequency * $i) / $sampleRate) * 12000)
                $writer.Write($sample)
            }
        }
        finally {
            $writer.Dispose()
        }
    }
    finally {
        $stream.Dispose()
    }
}

function Restore-Root {
    param([string]$Root)

    $backupRoot = Join-Path $Root ".screenshot-backup"
    $libraryPath = Join-Path $Root "library.json"
    $backupLibraryPath = Join-Path $backupRoot "library.json.bak"
    $missingMarkerPath = Join-Path $backupRoot "library.missing"
    $fixtureReleaseRoot = Join-Path (Join-Path $Root "Releases") "release_screenshot_drama_cd"

    Remove-Item -LiteralPath $fixtureReleaseRoot -Recurse -Force -ErrorAction SilentlyContinue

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
    param([string]$Root)

    $releasesRoot = Join-Path $Root "Releases"
    $backupRoot = Join-Path $Root ".screenshot-backup"
    $libraryPath = Join-Path $Root "library.json"
    $backupLibraryPath = Join-Path $backupRoot "library.json.bak"
    $fixtureReleaseRoot = Join-Path $releasesRoot "release_screenshot_drama_cd"
    $fixtureAudioPath = Join-Path $fixtureReleaseRoot "track-01.wav"
    $fixtureCoverPath = Join-Path $fixtureReleaseRoot "cover.png"

    New-Item -ItemType Directory -Force -Path $Root, $releasesRoot, $backupRoot, $fixtureReleaseRoot | Out-Null

    if ((Test-Path -LiteralPath $libraryPath) -and -not (Test-Path -LiteralPath $backupLibraryPath)) {
        Copy-Item -LiteralPath $libraryPath -Destination $backupLibraryPath -Force
    }
    elseif (-not (Test-Path -LiteralPath $libraryPath)) {
        New-Item -ItemType File -Force -Path (Join-Path $backupRoot "library.missing") | Out-Null
    }

    Copy-Item -LiteralPath (Join-Path $repoRoot "assets\brand\audixa-icon-master.png") -Destination $fixtureCoverPath -Force
    New-FixtureWav -Path $fixtureAudioPath

    $libraryJson = @(
        [ordered]@{
            id = "release_screenshot_drama_cd"
            workTitle = "Screenshot Drama Work"
            releaseTitle = "Audixa Startup Drama CD"
            creatorName = "Audixa Studio"
            releaseKind = "CD"
            genre = "Drama"
            releaseYear = 2026
            importedAt = ([DateTimeOffset]::Parse("2026-05-31T00:00:00+09:00")).ToString("o")
            sourceDrive = "Screenshot Fixture"
            coverAssetPath = $fixtureCoverPath
            tracks = @(
                [ordered]@{
                    id = "track_screenshot_01"
                    discNumber = 1
                    trackNumber = 1
                    title = "Prologue"
                    creatorName = "Audixa Studio"
                    durationSeconds = 20
                    assetPath = $fixtureAudioPath
                },
                [ordered]@{
                    id = "track_screenshot_02"
                    discNumber = 1
                    trackNumber = 2
                    title = "Preparing Cloud Sync"
                    creatorName = "Audixa Studio"
                    durationSeconds = 184
                    assetPath = $fixtureAudioPath
                },
                [ordered]@{
                    id = "track_screenshot_03"
                    discNumber = 1
                    trackNumber = 3
                    title = "Search and Playback"
                    creatorName = "Audixa Studio"
                    durationSeconds = 207
                    assetPath = $fixtureAudioPath
                }
            )
        },
        [ordered]@{
            id = "release_screenshot_audiobook"
            workTitle = "Screenshot Reading Work"
            releaseTitle = "Reading Collection Audixa Notes"
            creatorName = "Sample Narrator"
            releaseKind = "CD"
            genre = "Audiobook"
            releaseYear = 2025
            importedAt = ([DateTimeOffset]::Parse("2026-05-30T00:00:00+09:00")).ToString("o")
            sourceDrive = "Screenshot Fixture"
            coverAssetPath = $null
            tracks = @(
                [ordered]@{
                    id = "track_screenshot_04"
                    discNumber = 1
                    trackNumber = 1
                    title = "Introduction"
                    creatorName = "Sample Narrator"
                    durationSeconds = 305
                    assetPath = $fixtureAudioPath
                }
            )
        }
    )

    $libraryJson | ConvertTo-Json -Depth 10 | Set-Content -LiteralPath $libraryPath -Encoding UTF8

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

$seeded = foreach ($root in $targetRoots) {
    Seed-Root -Root $root
}

[pscustomobject]@{
    Status = "Seeded"
    Roots = $seeded.Count
    LibraryPaths = ($seeded.LibraryPath -join "; ")
}
