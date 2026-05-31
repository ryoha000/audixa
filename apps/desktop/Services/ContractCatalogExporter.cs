using System.Globalization;
using System.Security.Cryptography;
using System.Text.Json;
using Audixa.Desktop.Models;

namespace Audixa.Desktop.Services;

public sealed class ContractCatalogExporter
{
    private static readonly JsonSerializerOptions SerializerOptions = new()
    {
        WriteIndented = true,
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase
    };

    public async Task ExportAsync(
        string rootPath,
        IEnumerable<LibraryRelease> releases,
        CancellationToken cancellationToken = default)
    {
        var catalogPath = Path.Combine(rootPath, "catalog");
        var worksPath = Path.Combine(catalogPath, "works");
        Directory.CreateDirectory(worksPath);

        var manifestWorks = new List<object>();
        foreach (var release in releases)
        {
            var work = await CreateWorkContractAsync(release, cancellationToken);
            var workId = GetWorkId(release);
            var relativePath = $"catalog/works/{workId}.json";
            var workPath = Path.Combine(rootPath, relativePath.Replace('/', Path.DirectorySeparatorChar));

            await WriteJsonAsync(workPath, work, cancellationToken);
            manifestWorks.Add(new
            {
                id = workId,
                path = relativePath,
                sha256 = await ComputeSha256Async(workPath, cancellationToken),
                updatedAt = ToContractDateTime(release.ImportedAt)
            });
        }

        var manifest = new
        {
            schemaVersion = 1,
            libraryId = "library_personal",
            generatedAt = DateTimeOffset.UtcNow.ToString("O", CultureInfo.InvariantCulture),
            works = manifestWorks
        };

        await WriteJsonAsync(Path.Combine(catalogPath, "sync-manifest.json"), manifest, cancellationToken);
    }

    public static string GetWorkId(LibraryRelease release)
    {
        return "work_" + NormalizeId(string.IsNullOrWhiteSpace(release.Id) ? release.WorkTitle : release.Id);
    }

    public static string GetReleaseId(LibraryRelease release)
    {
        return "release_" + NormalizeId(release.Id);
    }

    public static string GetTrackId(LibraryRelease release, LibraryTrack track)
    {
        return "track_" + NormalizeId($"{release.Id}_{track.DiscNumber}_{track.TrackNumber}_{track.Id}");
    }

    public static string GetAudioAssetId(LibraryRelease release, LibraryTrack track)
    {
        return "asset_" + NormalizeId($"{release.Id}_{track.DiscNumber}_{track.TrackNumber}_audio");
    }

    public static string CreateStorageKey(LibraryRelease release, string assetKind, string sourcePath, int index)
    {
        var extension = Path.GetExtension(sourcePath).ToLowerInvariant();
        var workId = GetWorkId(release);
        return assetKind switch
        {
            "audio" => $"audio/{workId}/{index:000}{extension}",
            "cover_image" => $"covers/{workId}/front{extension}",
            "booklet" => $"booklets/{workId}/{index:000}{extension}",
            "cue_sheet" => $"cue/{workId}/{Path.GetFileName(sourcePath)}",
            _ => $"metadata/{workId}/{Path.GetFileName(sourcePath)}"
        };
    }

    public static async Task<LibraryAsset> CreateAssetAsync(
        LibraryRelease release,
        string path,
        string kind,
        int index,
        CancellationToken cancellationToken = default)
    {
        var fileInfo = new FileInfo(path);
        return new LibraryAsset
        {
            Id = "asset_" + NormalizeId($"{release.Id}_{kind}_{index}_{Path.GetFileNameWithoutExtension(path)}"),
            Kind = kind,
            Path = path,
            StorageKey = CreateStorageKey(release, kind, path, index),
            Sha256 = await ComputeSha256Async(path, cancellationToken),
            MimeType = GetMimeType(path),
            ByteLength = fileInfo.Exists ? fileInfo.Length : 0
        };
    }

    private static async Task<object> CreateWorkContractAsync(
        LibraryRelease release,
        CancellationToken cancellationToken)
    {
        NormalizeReleaseForContract(release);

        var workId = GetWorkId(release);
        var releaseId = GetReleaseId(release);
        var assets = new List<object>();
        var tracks = new List<object>();

        var trackIndex = 1;
        foreach (var track in release.Tracks.OrderBy(track => track.DiscNumber).ThenBy(track => track.TrackNumber))
        {
            var assetId = GetAudioAssetId(release, track);
            var storageKey = CreateStorageKey(release, "audio", track.AssetPath, trackIndex);
            var sha256 = File.Exists(track.AssetPath)
                ? await ComputeSha256Async(track.AssetPath, cancellationToken)
                : EmptySha256();
            var byteLength = File.Exists(track.AssetPath) ? new FileInfo(track.AssetPath).Length : 0;
            assets.Add(new
            {
                id = assetId,
                kind = "audio",
                storageKey,
                sha256,
                mimeType = GetMimeType(track.AssetPath),
                byteLength
            });
            tracks.Add(new
            {
                id = GetTrackId(release, track),
                index = trackIndex,
                title = string.IsNullOrWhiteSpace(track.Title) ? $"Track {trackIndex:00}" : track.Title,
                durationMs = Math.Max(0, track.DurationSeconds) * 1000,
                audioAssetId = assetId,
                spokenLanguage = (string?)null,
                contentTags = release.Tags.ToArray()
            });
            trackIndex++;
        }

        var extraIndex = 1;
        foreach (var asset in release.Assets)
        {
            if (File.Exists(asset.Path))
            {
                asset.Sha256 = string.IsNullOrWhiteSpace(asset.Sha256)
                    ? await ComputeSha256Async(asset.Path, cancellationToken)
                    : asset.Sha256;
                asset.ByteLength = asset.ByteLength <= 0 ? new FileInfo(asset.Path).Length : asset.ByteLength;
                asset.MimeType = string.IsNullOrWhiteSpace(asset.MimeType) ? GetMimeType(asset.Path) : asset.MimeType;
                asset.StorageKey = string.IsNullOrWhiteSpace(asset.StorageKey)
                    ? CreateStorageKey(release, asset.Kind, asset.Path, extraIndex)
                    : asset.StorageKey;
            }

            assets.Add(new
            {
                id = string.IsNullOrWhiteSpace(asset.Id) ? "asset_" + NormalizeId($"{release.Id}_{asset.Kind}_{extraIndex}") : EnsurePrefix(asset.Id, "asset_"),
                kind = NormalizeAssetKind(asset.Kind),
                storageKey = string.IsNullOrWhiteSpace(asset.StorageKey) ? CreateStorageKey(release, asset.Kind, asset.Path, extraIndex) : asset.StorageKey,
                sha256 = string.IsNullOrWhiteSpace(asset.Sha256) ? EmptySha256() : asset.Sha256,
                mimeType = string.IsNullOrWhiteSpace(asset.MimeType) ? GetMimeType(asset.Path) : asset.MimeType,
                byteLength = Math.Max(0, asset.ByteLength)
            });
            extraIndex++;
        }

        if (!string.IsNullOrWhiteSpace(release.CoverAssetPath) && File.Exists(release.CoverAssetPath) &&
            release.Assets.All(asset => !string.Equals(asset.Path, release.CoverAssetPath, StringComparison.OrdinalIgnoreCase)))
        {
            var cover = await CreateAssetAsync(release, release.CoverAssetPath, "cover_image", 1, cancellationToken);
            assets.Add(new
            {
                id = cover.Id,
                kind = cover.Kind,
                storageKey = cover.StorageKey,
                sha256 = cover.Sha256,
                mimeType = cover.MimeType,
                byteLength = cover.ByteLength
            });
        }

        return new
        {
            id = workId,
            title = release.WorkTitle,
            originalTitle = (string?)null,
            kind = NormalizeWorkKind(release.WorkKind),
            description = string.IsNullOrWhiteSpace(release.Description) ? null : release.Description,
            creators = release.Creators.Select(creator => new
            {
                id = EnsurePrefix(creator.Id, "creator_"),
                name = creator.Name,
                roles = creator.Roles.Select(NormalizeCreatorRole).Distinct(StringComparer.OrdinalIgnoreCase).ToArray()
            }).ToArray(),
            releases = new[]
            {
                new
                {
                    id = releaseId,
                    source = NormalizeReleaseSource(release.ReleaseKind),
                    mediaType = string.Equals(release.ReleaseKind, "CD", StringComparison.OrdinalIgnoreCase) ? "cd" : "local_files",
                    catalogId = (string?)null,
                    releasedAt = release.ReleaseYear is null ? null : $"{release.ReleaseYear.Value:0000}-01-01",
                    tracks,
                    assets
                }
            },
            tags = release.Tags.Distinct(StringComparer.CurrentCultureIgnoreCase).ToArray(),
            createdAt = ToContractDateTime(release.ImportedAt),
            updatedAt = ToContractDateTime(release.ImportedAt)
        };
    }

    private static void NormalizeReleaseForContract(LibraryRelease release)
    {
        release.WorkKind = NormalizeWorkKind(release.WorkKind);
        release.Tags = new([.. release.Tags.Select(tag => tag.Trim()).Where(tag => tag.Length > 0).Distinct(StringComparer.CurrentCultureIgnoreCase)]);
        release.Creators ??= [];
        if (release.Creators.Count == 0)
        {
            release.Creators.Add(new LibraryCreator
            {
                Name = string.IsNullOrWhiteSpace(release.CreatorName) ? "Unknown creator" : release.CreatorName.Trim(),
                Roles = ["other"]
            });
        }

        foreach (var creator in release.Creators)
        {
            creator.Id = EnsurePrefix(creator.Id, "creator_");
            creator.Name = string.IsNullOrWhiteSpace(creator.Name) ? "Unknown creator" : creator.Name.Trim();
            creator.Roles = new([.. creator.Roles.Select(NormalizeCreatorRole).Distinct(StringComparer.OrdinalIgnoreCase)]);
            if (creator.Roles.Count == 0)
            {
                creator.Roles.Add("other");
            }
        }
    }

    private static async Task WriteJsonAsync(string path, object value, CancellationToken cancellationToken)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        var tempPath = path + ".tmp";
        await using (var stream = File.Create(tempPath))
        {
            await JsonSerializer.SerializeAsync(stream, value, SerializerOptions, cancellationToken);
        }

        File.Move(tempPath, path, overwrite: true);
    }

    private static async Task<string> ComputeSha256Async(string path, CancellationToken cancellationToken)
    {
        await using var stream = File.OpenRead(path);
        var hash = await SHA256.HashDataAsync(stream, cancellationToken);
        return Convert.ToHexString(hash).ToLowerInvariant();
    }

    private static string GetMimeType(string path)
    {
        return Path.GetExtension(path).ToLowerInvariant() switch
        {
            ".flac" => "audio/flac",
            ".opus" => "audio/ogg",
            ".ogg" => "audio/ogg",
            ".mp3" => "audio/mpeg",
            ".m4a" => "audio/mp4",
            ".wav" => "audio/wav",
            ".jpg" or ".jpeg" => "image/jpeg",
            ".png" => "image/png",
            ".webp" => "image/webp",
            ".pdf" => "application/pdf",
            ".cue" => "application/x-cue",
            ".json" => "application/json",
            ".txt" or ".lrc" => "text/plain",
            _ => "application/octet-stream"
        };
    }

    private static string NormalizeAssetKind(string kind)
    {
        return kind is "audio" or "cover_image" or "booklet" or "cue_sheet" or "metadata" ? kind : "metadata";
    }

    private static string NormalizeWorkKind(string kind)
    {
        return kind is "music" or "spoken_word" or "drama" or "asmr" or "audiobook" or "sound_effect" or "other"
            ? kind
            : "other";
    }

    private static string NormalizeCreatorRole(string role)
    {
        return role is "author" or "circle" or "label" or "narrator" or "voice_actor" or "composer" or "performer" or "producer" or "publisher" or "other"
            ? role
            : "other";
    }

    private static string NormalizeReleaseSource(string releaseKind)
    {
        return string.Equals(releaseKind, "CD", StringComparison.OrdinalIgnoreCase) ? "cd" : "file_import";
    }

    private static string ToContractDateTime(DateTimeOffset value)
    {
        return value.ToUniversalTime().ToString("O", CultureInfo.InvariantCulture);
    }

    private static string EnsurePrefix(string value, string prefix)
    {
        var normalized = NormalizeId(value);
        return normalized.StartsWith(prefix, StringComparison.Ordinal) ? normalized : prefix + normalized;
    }

    private static string NormalizeId(string value)
    {
        var chars = value.ToLowerInvariant()
            .Select(character => char.IsAsciiLetterOrDigit(character) ? character : '_')
            .ToArray();
        var normalized = new string(chars).Trim('_');
        while (normalized.Contains("__", StringComparison.Ordinal))
        {
            normalized = normalized.Replace("__", "_", StringComparison.Ordinal);
        }

        return string.IsNullOrWhiteSpace(normalized) ? Guid.NewGuid().ToString("n") : normalized;
    }

    private static string EmptySha256()
    {
        return new string('0', 64);
    }
}
