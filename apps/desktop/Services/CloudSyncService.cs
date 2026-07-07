using System.Net;
using System.Net.Http.Json;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.Json.Serialization;
using Audixa.Desktop.Models;

namespace Audixa.Desktop.Services;

public sealed record CloudSyncWorkPlanItem(
    LibraryWork Work,
    string WorkId,
    string Signature,
    string ActionLabel,
    string Reason);

public sealed record CloudSyncDeletedWorkPlanItem(string WorkId);

public sealed record CloudSyncPlan(
    IReadOnlyList<CloudSyncWorkPlanItem> Works,
    IReadOnlyList<CloudSyncDeletedWorkPlanItem> DeletedWorks,
    bool CleanupLegacyDriveLayout = true)
{
    public int TotalItems => Works.Count + DeletedWorks.Count + (CleanupLegacyDriveLayout ? 1 : 0);
}

public sealed record CloudSyncProgress(
    int CurrentItemNumber,
    int CompletedItems,
    int TotalItems,
    string Operation,
    string CurrentTitle,
    string Detail);

public sealed record CloudSyncCheckpoint(string Kind, string EntityId);

public sealed class CloudSyncService
{
    private const string WorkSignatureVersion = "drive_encrypted_blob_v1";
    private const int DriveTransferConcurrency = 5;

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

    public async Task<CloudSyncPlan> CreatePlanAsync(
        IReadOnlyCollection<LibraryWork> works,
        CancellationToken cancellationToken = default)
    {
        var syncState = await LoadSyncStateAsync(cancellationToken);
        var workList = works
            .Select(work =>
            {
                var workId = GetWorkId(work);
                var signature = ComputeWorkSignature(work);
                var hasPreviousSignature = syncState.WorkSignatures.TryGetValue(workId, out var previousSignature);
                if (hasPreviousSignature && string.Equals(previousSignature, signature, StringComparison.Ordinal))
                {
                    return null;
                }

                var actionLabel = hasPreviousSignature ? "変更を送信" : "確認送信";
                var reason = hasPreviousSignature
                    ? "前回同期後にワーク情報、トラック、またはアセットが変わっています。"
                    : "このPCの同期履歴に未記録です。今回送ると、次回から未変更なら表示しません。";
                return new CloudSyncWorkPlanItem(work, workId, signature, actionLabel, reason);
            })
            .Where(item => item is not null)
            .Select(item => item!)
            .ToList();
        var publishedWorkIds = workList
            .Select(item => item.WorkId)
            .Concat(works.Select(GetWorkId))
            .ToHashSet(StringComparer.OrdinalIgnoreCase);
        var deletedWorkIds = await _libraryStore.LoadDeletedWorkIdsAsync(cancellationToken);
        var deleted = deletedWorkIds
            .Select(EnsureWorkId)
            .Where(id => !publishedWorkIds.Contains(id))
            .Distinct(StringComparer.OrdinalIgnoreCase)
            .OrderBy(id => id, StringComparer.OrdinalIgnoreCase)
            .Select(id => new CloudSyncDeletedWorkPlanItem(id))
            .ToList();

        return new CloudSyncPlan(workList, deleted);
    }

    public async Task SyncAsync(
        CloudSyncPlan plan,
        IProgress<CloudSyncProgress>? progress = null,
        Func<CloudSyncCheckpoint, CancellationToken, Task>? checkpointAsync = null,
        CancellationToken cancellationToken = default)
    {
        var options = await DesktopSyncOptions.LoadAsync(cancellationToken);
        var drive = new GoogleDriveAssetStore(options);
        var token = await EnsureDeviceTokenAsync(options, cancellationToken);
        var publishedWorkIds = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        var completed = 0;
        var total = plan.TotalItems;

        foreach (var item in plan.Works)
        {
            var work = item.Work;
            cancellationToken.ThrowIfCancellationRequested();
            var currentItemNumber = Math.Min(completed + 1, total);
            progress?.Report(new CloudSyncProgress(
                currentItemNumber,
                completed,
                total,
                "ワーク",
                work.WorkTitle,
                "ワークとアセットを同期しています"));
            var payload = await BuildWorkPayloadAsync(
                work,
                drive,
                currentItemNumber,
                completed,
                total,
                progress,
                checkpointAsync,
                cancellationToken);
            await PutJsonWithRetryAsync(options, token, $"/v1/works/{payload.Id}", payload, cancellationToken);
            publishedWorkIds.Add(payload.Id);
            completed++;
            await SaveCompletedWorkSyncStateAsync(item.WorkId, item.Signature, cancellationToken);
            if (checkpointAsync is not null)
            {
                await checkpointAsync(new CloudSyncCheckpoint("work", item.WorkId), cancellationToken);
            }

            progress?.Report(new CloudSyncProgress(
                currentItemNumber,
                completed,
                total,
                "ワーク",
                work.WorkTitle,
                "ワークを同期しました"));
        }

        var deleted = new List<string>();
        foreach (var item in plan.DeletedWorks.Where(item => !publishedWorkIds.Contains(item.WorkId)).DistinctBy(item => item.WorkId))
        {
            var workId = item.WorkId;
            var currentItemNumber = Math.Min(completed + 1, total);
            progress?.Report(new CloudSyncProgress(
                currentItemNumber,
                completed,
                total,
                "削除",
                workId,
                "削除済みワークをクラウドへ反映しています"));
            await SendWithRetryAsync(options, token, HttpMethod.Delete, $"/v1/works/{workId}", null, cancellationToken);
            deleted.Add(workId);
            completed++;
            await RemoveWorkSyncStateAsync(workId, cancellationToken);
            progress?.Report(new CloudSyncProgress(
                currentItemNumber,
                completed,
                total,
                "削除",
                workId,
                "削除を同期しました"));
        }

        if (deleted.Count > 0)
        {
            await _libraryStore.ClearDeletedWorkIdsAsync(deleted, cancellationToken);
            if (checkpointAsync is not null)
            {
                await checkpointAsync(new CloudSyncCheckpoint("deleted_works", string.Join(",", deleted)), cancellationToken);
            }
        }

        if (plan.CleanupLegacyDriveLayout)
        {
            var currentItemNumber = Math.Min(completed + 1, total);
            var cleanupProgress = new InlineProgress<string>(detail => progress?.Report(new CloudSyncProgress(
                currentItemNumber,
                completed,
                total,
                "Drive整理",
                "Google Drive",
                detail)));
            progress?.Report(new CloudSyncProgress(
                currentItemNumber,
                completed,
                total,
                "Drive整理",
                "Google Drive",
                "旧Drive配置を確認しています"));
            var trashedCount = await drive.CleanupLegacyPlaintextLayoutAsync(cleanupProgress, cancellationToken);
            completed++;
            progress?.Report(new CloudSyncProgress(
                currentItemNumber,
                completed,
                total,
                "Drive整理",
                "Google Drive",
                trashedCount == 0
                    ? "旧Drive配置は見つかりませんでした"
                    : $"旧Drive配置 {trashedCount} 件をゴミ箱へ移動しました"));
        }

        progress?.Report(new CloudSyncProgress(
            total,
            total,
            total,
            "完了",
            "",
            "同期が完了しました"));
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
        int currentItemNumber,
        int completedItems,
        int totalItems,
        IProgress<CloudSyncProgress>? progress,
        Func<CloudSyncCheckpoint, CancellationToken, Task>? checkpointAsync,
        CancellationToken cancellationToken)
    {
        NormalizeLocalWork(work);
        var workId = GetWorkId(work);
        var assets = new List<AssetPayload>();
        var tracks = new List<TrackPayload>();
        var assetProgress = new InlineProgress<string>(detail => progress?.Report(new CloudSyncProgress(
            currentItemNumber,
            completedItems,
            totalItems,
            "アセット",
            work.WorkTitle,
            detail)));

        var trackAssets = work.Tracks
            .OrderBy(track => track.DiscNumber)
            .ThenBy(track => track.TrackNumber)
            .Select(track => new TrackAssetUpload(track, EnsureAudioAsset(work, track), GetTrackId(work, track)))
            .ToList();
        var coverAsset = EnsureCoverAsset(work);
        var uploadAssets = trackAssets
            .Select(trackAsset => trackAsset.Asset)
            .Concat(coverAsset is null ? [] : [coverAsset])
            .DistinctBy(asset => asset.Id)
            .ToList();

        await UploadAssetsAsync(work, uploadAssets, drive, assetProgress, checkpointAsync, cancellationToken);

        foreach (var trackAsset in trackAssets)
        {
            var track = trackAsset.Track;
            var asset = trackAsset.Asset;
            assets.Add(ToAssetPayload(workId, asset, trackAsset.TrackId));
            tracks.Add(new TrackPayload(
                trackAsset.TrackId,
                track.DiscNumber,
                Math.Max(1, track.TrackNumber),
                string.IsNullOrWhiteSpace(track.Title) ? $"Track {track.TrackNumber:00}" : track.Title.Trim(),
                Math.Max(0, track.DurationSeconds) * 1000,
                asset.Id));
        }

        if (coverAsset is not null)
        {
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

    private static async Task UploadAssetsAsync(
        LibraryWork work,
        IReadOnlyList<LibraryAsset> assets,
        GoogleDriveAssetStore drive,
        IProgress<string>? progress,
        Func<CloudSyncCheckpoint, CancellationToken, Task>? checkpointAsync,
        CancellationToken cancellationToken)
    {
        using var transferSemaphore = new SemaphoreSlim(DriveTransferConcurrency);
        using var checkpointSemaphore = new SemaphoreSlim(1);
        var uploadTasks = assets.Select(async asset =>
        {
            await transferSemaphore.WaitAsync(cancellationToken);
            try
            {
                await drive.UploadAssetAsync(work, asset, progress, cancellationToken);
                if (checkpointAsync is not null)
                {
                    await checkpointSemaphore.WaitAsync(cancellationToken);
                    try
                    {
                        await checkpointAsync(new CloudSyncCheckpoint("asset", asset.Id), cancellationToken);
                    }
                    finally
                    {
                        checkpointSemaphore.Release();
                    }
                }
            }
            finally
            {
                transferSemaphore.Release();
            }
        }).ToList();

        await Task.WhenAll(uploadTasks);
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
        return Path.Combine(AudixaPaths.DataRoot, "device-token.json");
    }

    private static string SyncStatePath()
    {
        return Path.Combine(AudixaPaths.DataRoot, "sync-state.json");
    }

    public static void ClearSyncState()
    {
        var path = SyncStatePath();
        if (File.Exists(path))
        {
            File.Delete(path);
        }
    }

    private static async Task<SyncStateFile> LoadSyncStateAsync(CancellationToken cancellationToken)
    {
        var path = SyncStatePath();
        if (!File.Exists(path))
        {
            return new SyncStateFile();
        }

        await using var stream = File.OpenRead(path);
        return await JsonSerializer.DeserializeAsync<SyncStateFile>(stream, SerializerOptions, cancellationToken)
            ?? new SyncStateFile();
    }

    private static async Task SaveCompletedWorkSyncStateAsync(string workId, string signature, CancellationToken cancellationToken)
    {
        var state = await LoadSyncStateAsync(cancellationToken);
        state.WorkSignatures[workId] = signature;
        await SaveSyncStateFileAsync(state, cancellationToken);
    }

    private static async Task RemoveWorkSyncStateAsync(string workId, CancellationToken cancellationToken)
    {
        var state = await LoadSyncStateAsync(cancellationToken);
        state.WorkSignatures.Remove(workId);
        await SaveSyncStateFileAsync(state, cancellationToken);
    }

    private static async Task SaveSyncStateFileAsync(SyncStateFile state, CancellationToken cancellationToken)
    {
        state.UpdatedAt = DateTimeOffset.UtcNow.ToString("O");
        var path = SyncStatePath();
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        var tempPath = path + ".tmp";
        await using (var stream = File.Create(tempPath))
        {
            await JsonSerializer.SerializeAsync(stream, state, SerializerOptions, cancellationToken);
        }

        File.Move(tempPath, path, overwrite: true);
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

    private static string ComputeWorkSignature(LibraryWork work)
    {
        var signature = new WorkSignature(
            WorkSignatureVersion,
            GetWorkId(work),
            string.IsNullOrWhiteSpace(work.WorkTitle) ? "Untitled work" : work.WorkTitle.Trim(),
            NormalizeWorkKind(work.WorkKind),
            NormalizeSourceKind(work.SourceKind),
            work.Year,
            work.Creators
                .Select(creator => new CreatorSignature(EnsureCreatorId(creator.Id), NormalizeSignatureText(creator.Name)))
                .OrderBy(creator => creator.Id, StringComparer.Ordinal)
                .ToArray(),
            work.Tracks
                .OrderBy(track => track.DiscNumber)
                .ThenBy(track => track.TrackNumber)
                .Select(track => new TrackSignature(
                    GetTrackId(work, track),
                    Math.Max(1, track.DiscNumber),
                    Math.Max(1, track.TrackNumber),
                    NormalizeSignatureText(track.Title),
                    Math.Max(0, track.DurationSeconds),
                    NormalizeSignatureText(Path.GetFileName(track.AssetPath)),
                    File.Exists(track.AssetPath) ? new FileInfo(track.AssetPath).Length : 0))
                .ToArray(),
            ResolveCoverSignature(work),
            work.Tags
                .Select(tag => tag.Trim())
                .Where(tag => tag.Length > 0)
                .Distinct(StringComparer.CurrentCultureIgnoreCase)
                .OrderBy(tag => tag, StringComparer.Ordinal)
                .ToArray(),
            work.ImportedAt.ToUniversalTime().ToString("O"));
        var json = JsonSerializer.Serialize(signature, SerializerOptions);
        var bytes = SHA256.HashData(Encoding.UTF8.GetBytes(json));
        return Convert.ToHexString(bytes).ToLowerInvariant();
    }

    private static AssetSignature? ResolveCoverSignature(LibraryWork work)
    {
        if (string.IsNullOrWhiteSpace(work.CoverAssetPath) || !File.Exists(work.CoverAssetPath))
        {
            return null;
        }

        return new AssetSignature(
            NormalizeSignatureText(Path.GetFileName(work.CoverAssetPath)),
            new FileInfo(work.CoverAssetPath).Length);
    }

    private static string NormalizeSignatureText(string? value)
    {
        return string.IsNullOrWhiteSpace(value) ? "" : value.Trim();
    }

    private sealed record DeviceRegistrationResponse(string DeviceId, string DeviceToken);
    private sealed record DeviceTokenFile(string DeviceId, string DeviceToken);
    private sealed record TrackAssetUpload(LibraryTrack Track, LibraryAsset Asset, string TrackId);
    private sealed record SyncStateFile
    {
        public Dictionary<string, string> WorkSignatures { get; set; } = new(StringComparer.OrdinalIgnoreCase);
        public string? UpdatedAt { get; set; }
    }

    private sealed class InlineProgress<T>(Action<T> report) : IProgress<T>
    {
        public void Report(T value)
        {
            report(value);
        }
    }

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
    private sealed record WorkSignature(
        string Version,
        string Id,
        string Title,
        string Kind,
        string SourceKind,
        int? ReleaseYear,
        IReadOnlyList<CreatorSignature> Creators,
        IReadOnlyList<TrackSignature> Tracks,
        AssetSignature? Cover,
        IReadOnlyList<string> Tags,
        string ImportedAt);
    private sealed record CreatorSignature(string Id, string Name);
    private sealed record TrackSignature(
        string Id,
        int DiscNumber,
        int TrackNumber,
        string Title,
        int DurationSeconds,
        string FileName,
        long ByteLength);
    private sealed record AssetSignature(string FileName, long ByteLength);
}
