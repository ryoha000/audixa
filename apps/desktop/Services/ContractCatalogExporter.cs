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
        IEnumerable<LibraryWork> works,
        CancellationToken cancellationToken = default)
    {
        var catalogPath = Path.Combine(rootPath, "catalog");
        var worksPath = Path.Combine(catalogPath, "works");
        Directory.CreateDirectory(worksPath);

        var manifestWorks = new List<object>();
        foreach (var libraryWork in works)
        {
            var workContract = await CreateWorkContractAsync(libraryWork, cancellationToken);
            var workId = GetWorkId(libraryWork);
            var relativePath = $"catalog/works/{workId}.json";
            var workPath = Path.Combine(rootPath, relativePath.Replace('/', Path.DirectorySeparatorChar));

            await WriteJsonAsync(workPath, workContract, cancellationToken);
            manifestWorks.Add(new
            {
                id = workId,
                path = relativePath,
                sha256 = await ComputeSha256Async(workPath, cancellationToken),
                updatedAt = ToContractDateTime(libraryWork.ImportedAt)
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

    public static string GetWorkId(LibraryWork work)
    {
        return "work_" + NormalizeId(string.IsNullOrWhiteSpace(work.Id) ? work.WorkTitle : work.Id);
    }

    public static string GetTrackId(LibraryWork work, LibraryTrack track)
    {
        return "track_" + NormalizeId($"{work.Id}_{track.DiscNumber}_{track.TrackNumber}_{track.Id}");
    }

    public static string GetAudioAssetId(LibraryWork work, LibraryTrack track)
    {
        return "asset_" + NormalizeId($"{work.Id}_{track.DiscNumber}_{track.TrackNumber}_audio");
    }

    public static string CreateStorageKey(LibraryWork work, string assetKind, string sourcePath, int index)
    {
        var extension = Path.GetExtension(sourcePath).ToLowerInvariant();
        var workId = GetWorkId(work);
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
        LibraryWork work,
        string path,
        string kind,
        int index,
        CancellationToken cancellationToken = default)
    {
        var fileInfo = new FileInfo(path);
        return new LibraryAsset
        {
            Id = "asset_" + NormalizeId($"{work.Id}_{kind}_{index}_{Path.GetFileNameWithoutExtension(path)}"),
            Kind = kind,
            Path = path,
            StorageKey = CreateStorageKey(work, kind, path, index),
            Sha256 = await ComputeSha256Async(path, cancellationToken),
            MimeType = GetMimeType(path),
            ByteLength = fileInfo.Exists ? fileInfo.Length : 0
        };
    }

    private static async Task<object> CreateWorkContractAsync(
        LibraryWork work,
        CancellationToken cancellationToken)
    {
        NormalizeWorkForContract(work);

        var workId = GetWorkId(work);
        var assets = new List<object>();
        var tracks = new List<object>();

        var trackIndex = 1;
        foreach (var track in work.Tracks.OrderBy(track => track.DiscNumber).ThenBy(track => track.TrackNumber))
        {
            var assetId = GetAudioAssetId(work, track);
            var storageKey = CreateStorageKey(work, "audio", track.AssetPath, trackIndex);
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
                id = GetTrackId(work, track),
                index = trackIndex,
                title = string.IsNullOrWhiteSpace(track.Title) ? $"Track {trackIndex:00}" : track.Title,
                durationMs = Math.Max(0, track.DurationSeconds) * 1000,
                audioAssetId = assetId,
                spokenLanguage = (string?)null,
                contentTags = work.Tags.ToArray()
            });
            trackIndex++;
        }

        var extraIndex = 1;
        foreach (var asset in work.Assets)
        {
            if (File.Exists(asset.Path))
            {
                asset.Sha256 = string.IsNullOrWhiteSpace(asset.Sha256)
                    ? await ComputeSha256Async(asset.Path, cancellationToken)
                    : asset.Sha256;
                asset.ByteLength = asset.ByteLength <= 0 ? new FileInfo(asset.Path).Length : asset.ByteLength;
                asset.MimeType = string.IsNullOrWhiteSpace(asset.MimeType) ? GetMimeType(asset.Path) : asset.MimeType;
                asset.StorageKey = string.IsNullOrWhiteSpace(asset.StorageKey)
                    ? CreateStorageKey(work, asset.Kind, asset.Path, extraIndex)
                    : asset.StorageKey;
            }

            assets.Add(new
            {
                id = string.IsNullOrWhiteSpace(asset.Id) ? "asset_" + NormalizeId($"{work.Id}_{asset.Kind}_{extraIndex}") : EnsurePrefix(asset.Id, "asset_"),
                kind = NormalizeAssetKind(asset.Kind),
                storageKey = string.IsNullOrWhiteSpace(asset.StorageKey) ? CreateStorageKey(work, asset.Kind, asset.Path, extraIndex) : asset.StorageKey,
                sha256 = string.IsNullOrWhiteSpace(asset.Sha256) ? EmptySha256() : asset.Sha256,
                mimeType = string.IsNullOrWhiteSpace(asset.MimeType) ? GetMimeType(asset.Path) : asset.MimeType,
                byteLength = Math.Max(0, asset.ByteLength)
            });
            extraIndex++;
        }

        if (!string.IsNullOrWhiteSpace(work.CoverAssetPath) && File.Exists(work.CoverAssetPath) &&
            work.Assets.All(asset => !string.Equals(asset.Path, work.CoverAssetPath, StringComparison.OrdinalIgnoreCase)))
        {
            var cover = await CreateAssetAsync(work, work.CoverAssetPath, "cover_image", 1, cancellationToken);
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
            title = work.WorkTitle,
            originalTitle = (string?)null,
            kind = NormalizeWorkKind(work.WorkKind),
            creators = work.Creators.Select(creator => new
            {
                id = EnsurePrefix(creator.Id, "creator_"),
                name = creator.Name
            }).ToArray(),
            tracks,
            assets,
            tags = work.Tags.Distinct(StringComparer.CurrentCultureIgnoreCase).ToArray(),
            createdAt = ToContractDateTime(work.ImportedAt),
            updatedAt = ToContractDateTime(work.ImportedAt)
        };
    }

    private static void NormalizeWorkForContract(LibraryWork work)
    {
        work.WorkKind = NormalizeWorkKind(work.WorkKind);
        work.Tags = new([.. work.Tags.Select(tag => tag.Trim()).Where(tag => tag.Length > 0).Distinct(StringComparer.CurrentCultureIgnoreCase)]);
        work.Creators ??= [];
        if (work.Creators.Count == 0)
        {
            work.Creators.Add(new LibraryCreator
            {
                Name = string.IsNullOrWhiteSpace(work.CreatorName) ? "Unknown creator" : work.CreatorName.Trim()
            });
        }

        foreach (var creator in work.Creators)
        {
            creator.Id = EnsurePrefix(creator.Id, "creator_");
            creator.Name = string.IsNullOrWhiteSpace(creator.Name) ? "Unknown creator" : creator.Name.Trim();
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
