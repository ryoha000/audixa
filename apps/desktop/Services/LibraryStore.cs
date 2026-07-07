using System.Collections.ObjectModel;
using System.Text.Json;
using Audixa.Desktop.Models;

namespace Audixa.Desktop.Services;

public sealed class LibraryStore
{
    private static readonly JsonSerializerOptions SerializerOptions = new()
    {
        WriteIndented = true,
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase
    };

    public string RootPath { get; } = AudixaPaths.DataRoot;

    public string WorksPath => Path.Combine(RootPath, "Works");

    private string LibraryPath => Path.Combine(RootPath, "library.json");
    private string DeletedWorksPath => Path.Combine(RootPath, "deleted-works.json");

    public async Task<ObservableCollection<LibraryWork>> LoadAsync(CancellationToken cancellationToken = default)
    {
        AppLog.Info("Library load started", new Dictionary<string, object?>
        {
            ["libraryPath"] = LibraryPath,
            ["rootPath"] = RootPath,
            ["worksPath"] = WorksPath
        });

        try
        {
            Directory.CreateDirectory(RootPath);
            Directory.CreateDirectory(WorksPath);

            if (!File.Exists(LibraryPath))
            {
                AppLog.Info("Library load completed", new Dictionary<string, object?>
                {
                    ["libraryPath"] = LibraryPath,
                    ["missing"] = true,
                    ["workCount"] = 0,
                    ["trackCount"] = 0,
                    ["assetCount"] = 0
                });
                return [];
            }

            await using var stream = File.OpenRead(LibraryPath);
            var works = await JsonSerializer.DeserializeAsync<List<LibraryWork>>(
                stream,
                SerializerOptions,
                cancellationToken);

            var normalizedWorks = (works ?? [])
                .Select(NormalizeWork)
                .OrderByDescending(work => work.ImportedAt)
                .ThenBy(work => work.WorkTitle, StringComparer.CurrentCultureIgnoreCase)
                .ToList();

            AppLog.Info("Library load completed", new Dictionary<string, object?>
            {
                ["libraryPath"] = LibraryPath,
                ["missing"] = false,
                ["workCount"] = normalizedWorks.Count,
                ["trackCount"] = normalizedWorks.Sum(work => work.Tracks.Count),
                ["assetCount"] = normalizedWorks.Sum(work => work.Assets.Count)
            });

            return new ObservableCollection<LibraryWork>(normalizedWorks);
        }
        catch (Exception ex)
        {
            AppLog.Error("Library load failed", ex, new Dictionary<string, object?>
            {
                ["libraryPath"] = LibraryPath
            });
            throw;
        }
    }

    public async Task SaveAsync(IEnumerable<LibraryWork> works, CancellationToken cancellationToken = default)
    {
        AppLog.Info("Library save started", new Dictionary<string, object?>
        {
            ["libraryPath"] = LibraryPath,
            ["rootPath"] = RootPath,
            ["worksPath"] = WorksPath
        });

        try
        {
            Directory.CreateDirectory(RootPath);
            Directory.CreateDirectory(WorksPath);

            var orderedWorks = works.OrderByDescending(work => work.ImportedAt).ToList();
            var tempPath = LibraryPath + ".tmp";
            await using (var stream = File.Create(tempPath))
            {
                await JsonSerializer.SerializeAsync(
                    stream,
                    orderedWorks,
                    SerializerOptions,
                    cancellationToken);
            }

            File.Move(tempPath, LibraryPath, overwrite: true);
            AppLog.Info("Library save completed", new Dictionary<string, object?>
            {
                ["libraryPath"] = LibraryPath,
                ["workCount"] = orderedWorks.Count,
                ["trackCount"] = orderedWorks.Sum(work => work.Tracks.Count),
                ["assetCount"] = orderedWorks.Sum(work => work.Assets.Count),
                ["byteLength"] = new FileInfo(LibraryPath).Length
            });
        }
        catch (Exception ex)
        {
            AppLog.Error("Library save failed", ex, new Dictionary<string, object?>
            {
                ["libraryPath"] = LibraryPath
            });
            throw;
        }
    }

    public string CreateWorkDirectory(string workId)
    {
        var path = Path.Combine(WorksPath, workId);
        Directory.CreateDirectory(path);
        return path;
    }

    public string GetWorkDirectory(string workId)
    {
        return Path.Combine(WorksPath, workId);
    }

    private static LibraryWork NormalizeWork(LibraryWork work)
    {
        if (string.IsNullOrWhiteSpace(work.WorkKind))
        {
            work.WorkKind = "other";
        }

        work.SourceKind = NormalizeSourceKind(work.SourceKind);
        work.Tags = new ObservableCollection<string>(NormalizeTags(work.Tags ?? []));
        work.SearchAliases = new ObservableCollection<string>(NormalizeAliases(work.SearchAliases ?? []));
        work.Creators ??= [];
        work.Assets ??= [];
        work.Tracks ??= [];
        work.PlaybackHistory = new ObservableCollection<LibraryPlaybackEvent>(
            NormalizePlaybackEvents(work.PlaybackHistory ?? [], work.Tracks));
        work.Bookmarks = new ObservableCollection<LibraryBookmark>(
            NormalizeBookmarks(work.Bookmarks ?? [], work.Tracks));

        if (work.Creators.Count == 0 && !string.IsNullOrWhiteSpace(work.CreatorName))
        {
            work.Creators.Add(new LibraryCreator
            {
                Name = work.CreatorName.Trim()
            });
        }

        foreach (var creator in work.Creators)
        {
            if (string.IsNullOrWhiteSpace(creator.Id))
            {
                creator.Id = "creator_" + Guid.NewGuid().ToString("n");
            }

            creator.Name = string.IsNullOrWhiteSpace(creator.Name) ? "Unknown creator" : creator.Name.Trim();
        }

        foreach (var asset in work.Assets)
        {
            if (string.IsNullOrWhiteSpace(asset.Id))
            {
                asset.Id = "asset_" + Guid.NewGuid().ToString("n");
            }

            asset.Kind = NormalizeAssetKind(asset.Kind);
            asset.Path = string.IsNullOrWhiteSpace(asset.Path) ? "" : asset.Path.Trim();
            asset.DriveFileId = string.IsNullOrWhiteSpace(asset.DriveFileId) ? "" : asset.DriveFileId.Trim();
            asset.FileName = string.IsNullOrWhiteSpace(asset.FileName) ? Path.GetFileName(asset.Path) : asset.FileName.Trim();
            asset.ByteLength = asset.ByteLength <= 0 && File.Exists(asset.Path) ? new FileInfo(asset.Path).Length : Math.Max(0, asset.ByteLength);
        }

        NormalizeCoverAsset(work);

        work.CreatorName = work.Creators.Count == 0
            ? string.IsNullOrWhiteSpace(work.CreatorName) ? "Unknown creator" : work.CreatorName.Trim()
            : string.Join(" / ", work.Creators.Select(creator => creator.Name));

        foreach (var track in work.Tracks)
        {
            NormalizeTrack(track);
            if (work.SourceKind == "local_files")
            {
                RestoreLocalImportSourceTitle(track);
            }
        }

        return work;
    }

    private static void NormalizeCoverAsset(LibraryWork work)
    {
        work.CoverAssetPath = string.IsNullOrWhiteSpace(work.CoverAssetPath)
            ? null
            : work.CoverAssetPath.Trim();

        var hasUsableCoverPath = !string.IsNullOrWhiteSpace(work.CoverAssetPath) &&
            File.Exists(work.CoverAssetPath);
        if (!hasUsableCoverPath)
        {
            var coverAsset = work.Assets.FirstOrDefault(asset =>
                asset.Kind == "cover_image" &&
                !string.IsNullOrWhiteSpace(asset.Path) &&
                File.Exists(asset.Path));
            if (coverAsset is not null)
            {
                work.CoverAssetPath = coverAsset.Path;
                hasUsableCoverPath = true;
            }
        }

        if (!hasUsableCoverPath || string.IsNullOrWhiteSpace(work.CoverAssetPath))
        {
            return;
        }

        var hasCoverAsset = work.Assets.Any(asset =>
            asset.Kind == "cover_image" &&
            string.Equals(asset.Path, work.CoverAssetPath, StringComparison.OrdinalIgnoreCase));
        if (hasCoverAsset)
        {
            return;
        }

        var nextCoverIndex = work.Assets.Count(asset => asset.Kind == "cover_image") + 1;
        work.Assets.Add(LocalAssetFactory.Create(work, work.CoverAssetPath, "cover_image", nextCoverIndex));
    }

    private static void NormalizeTrack(LibraryTrack track)
    {
        if (string.IsNullOrWhiteSpace(track.Id))
        {
            track.Id = Guid.NewGuid().ToString("n");
        }

        track.DiscNumber = Math.Max(1, track.DiscNumber);
        track.TrackNumber = Math.Max(0, track.TrackNumber);
        track.Title = track.Title?.Trim() ?? "";
        track.CreatorName = track.CreatorName?.Trim() ?? "";
        track.AssetPath = track.AssetPath?.Trim() ?? "";
        track.DurationSeconds = Math.Max(0, track.DurationSeconds);
        track.PlaybackPositionSeconds = Math.Max(0, Math.Min(track.PlaybackPositionSeconds, track.DurationSeconds));
        track.PlayCount = Math.Max(0, track.PlayCount);
        track.SkipCount = Math.Max(0, track.SkipCount);
        track.SearchAliases = new ObservableCollection<string>(NormalizeAliases(track.SearchAliases ?? []));
        track.PlaybackHistory = new ObservableCollection<LibraryPlaybackEvent>(
            NormalizePlaybackEvents(track.PlaybackHistory ?? [], [track]));
        track.Bookmarks = new ObservableCollection<LibraryBookmark>(
            NormalizeBookmarks(track.Bookmarks ?? [], [track]));
    }

    private static void RestoreLocalImportSourceTitle(LibraryTrack track)
    {
        if (!LooksLikeFolderIndexedImportTitle(track.Title))
        {
            return;
        }

        var importedFileName = Path.GetFileNameWithoutExtension(track.AssetPath);
        if (string.IsNullOrWhiteSpace(importedFileName) || importedFileName.Length <= 4)
        {
            return;
        }

        if (!char.IsAsciiDigit(importedFileName[0]) ||
            !char.IsAsciiDigit(importedFileName[1]) ||
            !char.IsAsciiDigit(importedFileName[2]) ||
            importedFileName[3] != '-')
        {
            return;
        }

        var sourceTitle = importedFileName[4..].Trim();
        if (!string.IsNullOrWhiteSpace(sourceTitle))
        {
            track.Title = sourceTitle;
        }
    }

    private static bool LooksLikeFolderIndexedImportTitle(string title)
    {
        var separatorIndex = title.LastIndexOf('_');
        if (separatorIndex <= 0 || separatorIndex == title.Length - 1)
        {
            return false;
        }

        var indexPart = title[(separatorIndex + 1)..];
        return indexPart.Length is >= 2 and <= 4 && indexPart.All(char.IsAsciiDigit);
    }

    private static string NormalizeAssetKind(string kind)
    {
        return kind is "audio" or "cover_image" ? kind : "audio";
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

    public async Task<IReadOnlyList<string>> LoadDeletedWorkIdsAsync(CancellationToken cancellationToken = default)
    {
        AppLog.Info("Deleted Work ids load started", new Dictionary<string, object?>
        {
            ["deletedWorksPath"] = DeletedWorksPath
        });

        if (!File.Exists(DeletedWorksPath))
        {
            AppLog.Info("Deleted Work ids load completed", new Dictionary<string, object?>
            {
                ["deletedWorksPath"] = DeletedWorksPath,
                ["missing"] = true,
                ["deletedWorkCount"] = 0,
                ["deletedWorkIds"] = ""
            });
            return [];
        }

        try
        {
            await using var stream = File.OpenRead(DeletedWorksPath);
            var deletedWorkIds = await JsonSerializer.DeserializeAsync<List<string>>(stream, SerializerOptions, cancellationToken) ?? [];
            AppLog.Info("Deleted Work ids load completed", new Dictionary<string, object?>
            {
                ["deletedWorksPath"] = DeletedWorksPath,
                ["missing"] = false,
                ["deletedWorkCount"] = deletedWorkIds.Count,
                ["deletedWorkIds"] = FormatWorkIds(deletedWorkIds)
            });
            return deletedWorkIds;
        }
        catch (Exception ex)
        {
            AppLog.Error("Deleted Work ids load failed", ex, new Dictionary<string, object?>
            {
                ["deletedWorksPath"] = DeletedWorksPath
            });
            throw;
        }
    }

    public async Task MarkWorkDeletedAsync(string workId, CancellationToken cancellationToken = default)
    {
        AppLog.Info("Mark Work deleted started", new Dictionary<string, object?>
        {
            ["workId"] = workId
        });
        var deleted = (await LoadDeletedWorkIdsAsync(cancellationToken)).ToHashSet(StringComparer.OrdinalIgnoreCase);
        deleted.Add(workId);
        await SaveDeletedWorkIdsAsync(deleted, cancellationToken);
        AppLog.Info("Mark Work deleted completed", new Dictionary<string, object?>
        {
            ["workId"] = workId,
            ["deletedWorkCount"] = deleted.Count,
            ["deletedWorkIds"] = FormatWorkIds(deleted)
        });
    }

    public async Task ClearDeletedWorkIdsAsync(IEnumerable<string> workIds, CancellationToken cancellationToken = default)
    {
        var requestedWorkIds = workIds.ToList();
        AppLog.Info("Clear deleted Work ids started", new Dictionary<string, object?>
        {
            ["requestedWorkCount"] = requestedWorkIds.Count,
            ["requestedWorkIds"] = FormatWorkIds(requestedWorkIds)
        });
        var remove = requestedWorkIds
            .SelectMany(workId => new[] { workId, EnsureSyncWorkId(workId) })
            .ToHashSet(StringComparer.OrdinalIgnoreCase);
        var existingDeleted = await LoadDeletedWorkIdsAsync(cancellationToken);
        var deleted = existingDeleted
            .Where(workId => !remove.Contains(workId) && !remove.Contains(EnsureSyncWorkId(workId)))
            .ToList();
        await SaveDeletedWorkIdsAsync(deleted, cancellationToken);
        AppLog.Info("Clear deleted Work ids completed", new Dictionary<string, object?>
        {
            ["requestedWorkCount"] = requestedWorkIds.Count,
            ["requestedWorkIds"] = FormatWorkIds(requestedWorkIds),
            ["removedWorkCount"] = existingDeleted.Count - deleted.Count,
            ["deletedWorkCount"] = deleted.Count,
            ["deletedWorkIds"] = FormatWorkIds(deleted)
        });
    }

    public async Task UnmarkWorkDeletedAsync(string workId, CancellationToken cancellationToken = default)
    {
        await ClearDeletedWorkIdsAsync([workId], cancellationToken);
    }

    private async Task SaveDeletedWorkIdsAsync(IEnumerable<string> workIds, CancellationToken cancellationToken)
    {
        Directory.CreateDirectory(RootPath);
        var distinctWorkIds = workIds.Distinct(StringComparer.OrdinalIgnoreCase).OrderBy(id => id).ToList();
        AppLog.Info("Deleted Work ids save started", new Dictionary<string, object?>
        {
            ["deletedWorksPath"] = DeletedWorksPath,
            ["deletedWorkCount"] = distinctWorkIds.Count,
            ["deletedWorkIds"] = FormatWorkIds(distinctWorkIds)
        });
        var tempPath = DeletedWorksPath + ".tmp";

        try
        {
            await using (var stream = File.Create(tempPath))
            {
                await JsonSerializer.SerializeAsync(stream, distinctWorkIds, SerializerOptions, cancellationToken);
            }

            File.Move(tempPath, DeletedWorksPath, overwrite: true);
            AppLog.Info("Deleted Work ids save completed", new Dictionary<string, object?>
            {
                ["deletedWorksPath"] = DeletedWorksPath,
                ["deletedWorkCount"] = distinctWorkIds.Count,
                ["deletedWorkIds"] = FormatWorkIds(distinctWorkIds),
                ["byteLength"] = new FileInfo(DeletedWorksPath).Length
            });
        }
        catch (Exception ex)
        {
            AppLog.Error("Deleted Work ids save failed", ex, new Dictionary<string, object?>
            {
                ["deletedWorksPath"] = DeletedWorksPath,
                ["deletedWorkCount"] = distinctWorkIds.Count,
                ["deletedWorkIds"] = FormatWorkIds(distinctWorkIds)
            });
            throw;
        }
    }

    private static string EnsureSyncWorkId(string value)
    {
        var normalized = NormalizeSyncId(value);
        return normalized.StartsWith("work_", StringComparison.Ordinal) ? normalized : "work_" + normalized;
    }

    private static string NormalizeSyncId(string value)
    {
        var chars = value.ToLowerInvariant()
            .Select(character => char.IsAsciiLetterOrDigit(character) ? character : '_')
            .ToArray();
        var normalized = new string(chars).Trim('_');
        while (normalized.Contains("__", StringComparison.Ordinal))
        {
            normalized = normalized.Replace("__", "_", StringComparison.Ordinal);
        }

        return string.IsNullOrWhiteSpace(normalized) ? value.Trim() : normalized;
    }

    private static string FormatWorkIds(IEnumerable<string> workIds)
    {
        return string.Join("|", workIds);
    }

    private static IEnumerable<string> NormalizeTags(IEnumerable<string> tags)
    {
        return tags
            .Select(tag => tag.Trim())
            .Where(tag => tag.Length > 0)
            .Distinct(StringComparer.CurrentCultureIgnoreCase)
            .OrderBy(tag => tag, StringComparer.CurrentCultureIgnoreCase);
    }

    private static IEnumerable<string> NormalizeAliases(IEnumerable<string> aliases)
    {
        return aliases
            .Select(alias => alias.Trim())
            .Where(alias => alias.Length > 0)
            .Distinct(StringComparer.CurrentCultureIgnoreCase)
            .OrderBy(alias => alias, StringComparer.CurrentCultureIgnoreCase);
    }

    private static IEnumerable<LibraryPlaybackEvent> NormalizePlaybackEvents(
        IEnumerable<LibraryPlaybackEvent> events,
        IEnumerable<LibraryTrack> tracks)
    {
        var trackIds = tracks
            .Where(track => !string.IsNullOrWhiteSpace(track.Id))
            .Select(track => track.Id)
            .ToHashSet(StringComparer.OrdinalIgnoreCase);

        return events
            .Where(playbackEvent => playbackEvent is not null)
            .Select(playbackEvent =>
            {
                if (string.IsNullOrWhiteSpace(playbackEvent.Id))
                {
                    playbackEvent.Id = "event_" + Guid.NewGuid().ToString("n");
                }

                playbackEvent.TrackId = playbackEvent.TrackId?.Trim() ?? "";
                playbackEvent.Kind = string.IsNullOrWhiteSpace(playbackEvent.Kind)
                    ? "play"
                    : playbackEvent.Kind.Trim();
                playbackEvent.PositionSeconds = Math.Max(0, playbackEvent.PositionSeconds);
                return playbackEvent;
            })
            .Where(playbackEvent => playbackEvent.TrackId.Length == 0 || trackIds.Count == 0 || trackIds.Contains(playbackEvent.TrackId))
            .OrderByDescending(playbackEvent => playbackEvent.OccurredAt)
            .Take(200);
    }

    private static IEnumerable<LibraryBookmark> NormalizeBookmarks(
        IEnumerable<LibraryBookmark> bookmarks,
        IEnumerable<LibraryTrack> tracks)
    {
        var trackIds = tracks
            .Where(track => !string.IsNullOrWhiteSpace(track.Id))
            .Select(track => track.Id)
            .ToHashSet(StringComparer.OrdinalIgnoreCase);

        return bookmarks
            .Where(bookmark => bookmark is not null)
            .Select(bookmark =>
            {
                if (string.IsNullOrWhiteSpace(bookmark.Id))
                {
                    bookmark.Id = "bookmark_" + Guid.NewGuid().ToString("n");
                }

                bookmark.TrackId = bookmark.TrackId?.Trim() ?? "";
                bookmark.Title = bookmark.Title?.Trim() ?? "";
                bookmark.PositionSeconds = Math.Max(0, bookmark.PositionSeconds);
                return bookmark;
            })
            .Where(bookmark => bookmark.TrackId.Length == 0 || trackIds.Count == 0 || trackIds.Contains(bookmark.TrackId))
            .OrderBy(bookmark => bookmark.PositionSeconds)
            .ThenBy(bookmark => bookmark.CreatedAt);
    }
}
