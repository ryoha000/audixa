using System.Net;
using System.Net.Http.Json;
using System.Text.Json;
using System.Text.Json.Serialization;
using Audixa.Desktop.Models;

namespace Audixa.Desktop.Services;

public sealed class CloudSyncService
{
    private static readonly JsonSerializerOptions SerializerOptions = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase,
        PropertyNameCaseInsensitive = true,
        DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull
    };

    private readonly LibraryStore _libraryStore;
    private readonly HttpClient _httpClient;

    public CloudSyncService(LibraryStore libraryStore, HttpClient? httpClient = null)
    {
        _libraryStore = libraryStore;
        _httpClient = httpClient ?? new HttpClient();
    }

    public async Task SyncAsync(
        IReadOnlyCollection<LibraryWork> works,
        IProgress<string>? progress = null,
        CancellationToken cancellationToken = default)
    {
        var options = await DesktopSyncOptions.LoadAsync(cancellationToken);
        var drive = new GoogleDriveAssetStore(options);
        var token = await EnsureDeviceTokenAsync(options, cancellationToken);
        var publishedWorkIds = new HashSet<string>(StringComparer.OrdinalIgnoreCase);

        foreach (var work in works)
        {
            cancellationToken.ThrowIfCancellationRequested();
            progress?.Report($"同期中: {work.WorkTitle}");
            var payload = await BuildWorkPayloadAsync(work, drive, progress, cancellationToken);
            await PutJsonWithRetryAsync(options, token, $"/v1/works/{payload.Id}", payload, cancellationToken);
            publishedWorkIds.Add(payload.Id);
        }

        var deletedWorkIds = await _libraryStore.LoadDeletedWorkIdsAsync(cancellationToken);
        var deleted = new List<string>();
        foreach (var workId in deletedWorkIds.Select(EnsureWorkId).Where(id => !publishedWorkIds.Contains(id)).Distinct(StringComparer.OrdinalIgnoreCase))
        {
            progress?.Report($"削除を同期中: {workId}");
            await SendWithRetryAsync(options, token, HttpMethod.Delete, $"/v1/works/{workId}", null, cancellationToken);
            deleted.Add(workId);
        }

        if (deleted.Count > 0)
        {
            await _libraryStore.ClearDeletedWorkIdsAsync(deleted, cancellationToken);
        }
    }

    public static string GetWorkId(LibraryWork work)
    {
        return EnsureWorkId(work.Id);
    }

    public static string GetTrackId(LibraryWork work, LibraryTrack track)
    {
        return "track_" + NormalizeId($"{work.Id}_{track.DiscNumber}_{track.TrackNumber}_{track.Id}");
    }

    private async Task<WorkPayload> BuildWorkPayloadAsync(
        LibraryWork work,
        GoogleDriveAssetStore drive,
        IProgress<string>? progress,
        CancellationToken cancellationToken)
    {
        NormalizeLocalWork(work);
        var workId = GetWorkId(work);
        var assets = new List<AssetPayload>();
        var tracks = new List<TrackPayload>();

        foreach (var track in work.Tracks.OrderBy(track => track.DiscNumber).ThenBy(track => track.TrackNumber))
        {
            var asset = EnsureAudioAsset(work, track);
            await drive.UploadAssetAsync(work, asset, progress, cancellationToken);
            assets.Add(ToAssetPayload(workId, asset, GetTrackId(work, track)));
            tracks.Add(new TrackPayload(
                GetTrackId(work, track),
                track.DiscNumber,
                Math.Max(1, track.TrackNumber),
                string.IsNullOrWhiteSpace(track.Title) ? $"Track {track.TrackNumber:00}" : track.Title.Trim(),
                Math.Max(0, track.DurationSeconds) * 1000,
                asset.Id));
        }

        var coverAsset = EnsureCoverAsset(work);
        if (coverAsset is not null)
        {
            await drive.UploadAssetAsync(work, coverAsset, progress, cancellationToken);
            assets.Add(ToAssetPayload(workId, coverAsset, null));
        }

        var creators = work.Creators.Count == 0
            ? [new LibraryCreator { Name = string.IsNullOrWhiteSpace(work.CreatorName) ? "Unknown creator" : work.CreatorName.Trim() }]
            : work.Creators.ToList();
        return new WorkPayload(
            workId,
            work.WorkTitle.Trim(),
            null,
            NormalizeWorkKind(work.WorkKind),
            NormalizeSourceKind(work.SourceKind),
            work.Year,
            creators.Select(creator => new CreatorPayload(
                EnsureCreatorId(creator.Id),
                string.IsNullOrWhiteSpace(creator.Name) ? "Unknown creator" : creator.Name.Trim(),
                string.IsNullOrWhiteSpace(creator.Name) ? "Unknown creator" : creator.Name.Trim())).ToArray(),
            tracks,
            assets,
            work.Tags.Select(tag => tag.Trim()).Where(tag => tag.Length > 0).Distinct(StringComparer.CurrentCultureIgnoreCase).ToArray(),
            work.ImportedAt.ToUniversalTime().ToString("O"),
            DateTimeOffset.UtcNow.ToString("O"));
    }

    private static LibraryAsset EnsureAudioAsset(LibraryWork work, LibraryTrack track)
    {
        var existing = work.Assets.FirstOrDefault(asset =>
            asset.Kind == "audio" &&
            string.Equals(asset.Path, track.AssetPath, StringComparison.OrdinalIgnoreCase));
        if (existing is not null)
        {
            existing.Id = EnsureAssetId(existing.Id);
            existing.FileName = string.IsNullOrWhiteSpace(existing.FileName) ? Path.GetFileName(existing.Path) : existing.FileName;
            existing.ByteLength = existing.ByteLength <= 0 && File.Exists(existing.Path) ? new FileInfo(existing.Path).Length : existing.ByteLength;
            return existing;
        }

        var asset = new LibraryAsset
        {
            Id = "asset_" + NormalizeId($"{work.Id}_{track.DiscNumber}_{track.TrackNumber}_{track.Id}_audio"),
            Kind = "audio",
            Path = track.AssetPath,
            FileName = Path.GetFileName(track.AssetPath),
            ByteLength = File.Exists(track.AssetPath) ? new FileInfo(track.AssetPath).Length : 0
        };
        work.Assets.Add(asset);
        return asset;
    }

    private static LibraryAsset? EnsureCoverAsset(LibraryWork work)
    {
        if (string.IsNullOrWhiteSpace(work.CoverAssetPath) || !File.Exists(work.CoverAssetPath))
        {
            return null;
        }

        var existing = work.Assets.FirstOrDefault(asset =>
            asset.Kind == "cover_image" &&
            string.Equals(asset.Path, work.CoverAssetPath, StringComparison.OrdinalIgnoreCase));
        if (existing is not null)
        {
            existing.Id = EnsureAssetId(existing.Id);
            existing.FileName = string.IsNullOrWhiteSpace(existing.FileName) ? Path.GetFileName(existing.Path) : existing.FileName;
            existing.ByteLength = existing.ByteLength <= 0 ? new FileInfo(existing.Path).Length : existing.ByteLength;
            return existing;
        }

        var asset = new LibraryAsset
        {
            Id = "asset_" + NormalizeId($"{work.Id}_cover_front"),
            Kind = "cover_image",
            Path = work.CoverAssetPath,
            FileName = Path.GetFileName(work.CoverAssetPath),
            ByteLength = new FileInfo(work.CoverAssetPath).Length
        };
        work.Assets.Add(asset);
        return asset;
    }

    private static AssetPayload ToAssetPayload(string workId, LibraryAsset asset, string? trackId)
    {
        return new AssetPayload(
            EnsureAssetId(asset.Id),
            workId,
            trackId,
            asset.Kind == "cover_image" ? "cover_image" : "audio",
            asset.DriveFileId,
            string.IsNullOrWhiteSpace(asset.FileName) ? Path.GetFileName(asset.Path) : asset.FileName,
            asset.ByteLength <= 0 && File.Exists(asset.Path) ? new FileInfo(asset.Path).Length : asset.ByteLength);
    }

    private async Task<string> EnsureDeviceTokenAsync(DesktopSyncOptions options, CancellationToken cancellationToken)
    {
        var path = DeviceTokenPath();
        if (File.Exists(path))
        {
            await using var stream = File.OpenRead(path);
            var saved = await JsonSerializer.DeserializeAsync<DeviceTokenFile>(stream, SerializerOptions, cancellationToken);
            if (!string.IsNullOrWhiteSpace(saved?.DeviceToken))
            {
                return saved.DeviceToken;
            }
        }

        var registration = await RegisterDeviceAsync(options, cancellationToken);
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        await using var output = File.Create(path);
        await JsonSerializer.SerializeAsync(output, registration, SerializerOptions, cancellationToken);
        return registration.DeviceToken;
    }

    private async Task<DeviceTokenFile> RegisterDeviceAsync(DesktopSyncOptions options, CancellationToken cancellationToken)
    {
        using var response = await _httpClient.PostAsJsonAsync(
            new Uri(new Uri(options.ApiBaseUrl.TrimEnd('/') + "/"), "v1/devices/register"),
            new { deviceName = Environment.MachineName, platform = "desktop" },
            SerializerOptions,
            cancellationToken);
        response.EnsureSuccessStatusCode();
        var registration = await response.Content.ReadFromJsonAsync<DeviceRegistrationResponse>(SerializerOptions, cancellationToken);
        if (registration is null || string.IsNullOrWhiteSpace(registration.DeviceToken))
        {
            throw new InvalidOperationException("Worker did not return a device token.");
        }

        return new DeviceTokenFile(registration.DeviceId, registration.DeviceToken);
    }

    private async Task PutJsonWithRetryAsync<T>(DesktopSyncOptions options, string token, string path, T value, CancellationToken cancellationToken)
    {
        var content = JsonContent.Create(value, options: SerializerOptions);
        await SendWithRetryAsync(options, token, HttpMethod.Put, path, content, cancellationToken);
    }

    private async Task SendWithRetryAsync(DesktopSyncOptions options, string token, HttpMethod method, string path, HttpContent? content, CancellationToken cancellationToken)
    {
        using var request = new HttpRequestMessage(method, new Uri(new Uri(options.ApiBaseUrl.TrimEnd('/') + "/"), path.TrimStart('/')))
        {
            Content = content
        };
        request.Headers.Authorization = new System.Net.Http.Headers.AuthenticationHeaderValue("Bearer", token);
        using var response = await _httpClient.SendAsync(request, cancellationToken);
        if (response.StatusCode == HttpStatusCode.Unauthorized)
        {
            File.Delete(DeviceTokenPath());
        }

        response.EnsureSuccessStatusCode();
    }

    private static string DeviceTokenPath()
    {
        return Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Audixa", "device-token.json");
    }

    private static void NormalizeLocalWork(LibraryWork work)
    {
        work.WorkKind = NormalizeWorkKind(work.WorkKind);
        work.SourceKind = NormalizeSourceKind(work.SourceKind);
        work.WorkTitle = string.IsNullOrWhiteSpace(work.WorkTitle) ? "Untitled work" : work.WorkTitle.Trim();
        foreach (var creator in work.Creators)
        {
            creator.Id = EnsureCreatorId(creator.Id);
            creator.Name = string.IsNullOrWhiteSpace(creator.Name) ? "Unknown creator" : creator.Name.Trim();
        }
    }

    private static string NormalizeWorkKind(string kind)
    {
        return kind is "music" or "spoken_word" or "drama" or "asmr" or "audiobook" or "sound_effect" or "other" ? kind : "other";
    }

    private static string NormalizeSourceKind(string kind)
    {
        return kind switch
        {
            "CD" or "cd" => "cd",
            "file_import" or "local_files" => "local_files",
            "dlsite" => "dlsite",
            "dmm" => "dmm",
            _ => "other"
        };
    }

    private static string EnsureWorkId(string value)
    {
        var normalized = NormalizeId(value);
        return normalized.StartsWith("work_", StringComparison.Ordinal) ? normalized : "work_" + normalized;
    }

    private static string EnsureCreatorId(string value)
    {
        var normalized = NormalizeId(value);
        return normalized.StartsWith("creator_", StringComparison.Ordinal) ? normalized : "creator_" + normalized;
    }

    private static string EnsureAssetId(string value)
    {
        var normalized = NormalizeId(value);
        return normalized.StartsWith("asset_", StringComparison.Ordinal) ? normalized : "asset_" + normalized;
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

    private sealed record DeviceRegistrationResponse(string DeviceId, string DeviceToken);
    private sealed record DeviceTokenFile(string DeviceId, string DeviceToken);

    private sealed record WorkPayload(
        string Id,
        string Title,
        string? OriginalTitle,
        string Kind,
        string SourceKind,
        int? ReleaseYear,
        IReadOnlyList<CreatorPayload> Creators,
        IReadOnlyList<TrackPayload> Tracks,
        IReadOnlyList<AssetPayload> Assets,
        IReadOnlyList<string> Tags,
        string ImportedAt,
        string UpdatedAt);

    private sealed record CreatorPayload(string Id, string Name, string SortName);
    private sealed record TrackPayload(string Id, int DiscNumber, int TrackNumber, string Title, int DurationMs, string AudioAssetId);
    private sealed record AssetPayload(string Id, string WorkId, string? TrackId, string Kind, string DriveFileId, string FileName, long ByteLength);
}
