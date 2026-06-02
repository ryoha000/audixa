using System.Collections.ObjectModel;
using System.Text.Json;
using Audixa.Desktop.Models;

namespace Audixa.Desktop.Services;

public sealed class LibraryStore
{
    private readonly ContractCatalogExporter _contractCatalogExporter = new();

    private static readonly JsonSerializerOptions SerializerOptions = new()
    {
        WriteIndented = true,
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase
    };

    public string RootPath { get; } = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
        "Audixa");

    public string WorksPath => Path.Combine(RootPath, "Works");

    private string LibraryPath => Path.Combine(RootPath, "library.json");

    public async Task<ObservableCollection<LibraryWork>> LoadAsync(CancellationToken cancellationToken = default)
    {
        Directory.CreateDirectory(RootPath);
        Directory.CreateDirectory(WorksPath);

        if (!File.Exists(LibraryPath))
        {
            return [];
        }

        await using var stream = File.OpenRead(LibraryPath);
        var works = await JsonSerializer.DeserializeAsync<List<LibraryWork>>(
            stream,
            SerializerOptions,
            cancellationToken);

        return new ObservableCollection<LibraryWork>(
            (works ?? [])
            .Select(NormalizeWork)
            .OrderByDescending(work => work.ImportedAt)
            .ThenBy(work => work.WorkTitle, StringComparer.CurrentCultureIgnoreCase));
    }

    public async Task SaveAsync(IEnumerable<LibraryWork> works, CancellationToken cancellationToken = default)
    {
        Directory.CreateDirectory(RootPath);
        Directory.CreateDirectory(WorksPath);

        var tempPath = LibraryPath + ".tmp";
        await using (var stream = File.Create(tempPath))
        {
            await JsonSerializer.SerializeAsync(
                stream,
                works.OrderByDescending(work => work.ImportedAt).ToList(),
                SerializerOptions,
                cancellationToken);
        }

        File.Move(tempPath, LibraryPath, overwrite: true);
        await _contractCatalogExporter.ExportAsync(RootPath, works.Select(NormalizeWork), cancellationToken);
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

        work.Tags = new ObservableCollection<string>(NormalizeTags(work.Tags ?? []));
        work.SearchAliases = new ObservableCollection<string>(NormalizeAliases(work.SearchAliases ?? []));
        work.Creators ??= [];
        work.Assets ??= [];
        work.Tracks ??= [];
        work.PlaybackHistory = new ObservableCollection<LibraryPlaybackEvent>(
            NormalizePlaybackEvents(work.PlaybackHistory ?? [], work.Tracks));
        work.Bookmarks = new ObservableCollection<LibraryBookmark>(
            NormalizeBookmarks(work.Bookmarks ?? [], work.Tracks));
        work.Memos = new ObservableCollection<LibraryMemo>(
            NormalizeMemos(work.Memos ?? [], work.Tracks));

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

            asset.Kind = string.IsNullOrWhiteSpace(asset.Kind) ? "metadata" : asset.Kind.Trim();
            asset.Path = string.IsNullOrWhiteSpace(asset.Path) ? "" : asset.Path.Trim();
            asset.MimeType = string.IsNullOrWhiteSpace(asset.MimeType) ? "application/octet-stream" : asset.MimeType.Trim();
            asset.StorageKey = string.IsNullOrWhiteSpace(asset.StorageKey) ? "" : asset.StorageKey.Trim();
        }

        work.CreatorName = work.Creators.Count == 0
            ? string.IsNullOrWhiteSpace(work.CreatorName) ? "Unknown creator" : work.CreatorName.Trim()
            : string.Join(" / ", work.Creators.Select(creator => creator.Name));

        foreach (var track in work.Tracks)
        {
            NormalizeTrack(track);
        }

        return work;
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
        track.Memos = new ObservableCollection<LibraryMemo>(
            NormalizeMemos(track.Memos ?? [], [track]));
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
                bookmark.Note = bookmark.Note?.Trim() ?? "";
                bookmark.PositionSeconds = Math.Max(0, bookmark.PositionSeconds);
                return bookmark;
            })
            .Where(bookmark => bookmark.TrackId.Length == 0 || trackIds.Count == 0 || trackIds.Contains(bookmark.TrackId))
            .OrderBy(bookmark => bookmark.PositionSeconds)
            .ThenBy(bookmark => bookmark.CreatedAt);
    }

    private static IEnumerable<LibraryMemo> NormalizeMemos(
        IEnumerable<LibraryMemo> memos,
        IEnumerable<LibraryTrack> tracks)
    {
        var trackIds = tracks
            .Where(track => !string.IsNullOrWhiteSpace(track.Id))
            .Select(track => track.Id)
            .ToHashSet(StringComparer.OrdinalIgnoreCase);

        return memos
            .Where(memo => memo is not null)
            .Select(memo =>
            {
                if (string.IsNullOrWhiteSpace(memo.Id))
                {
                    memo.Id = "memo_" + Guid.NewGuid().ToString("n");
                }

                memo.TrackId = memo.TrackId?.Trim() ?? "";
                memo.Text = memo.Text?.Trim() ?? "";
                memo.PositionSeconds = Math.Max(0, memo.PositionSeconds);
                return memo;
            })
            .Where(memo => memo.TrackId.Length == 0 || trackIds.Count == 0 || trackIds.Contains(memo.TrackId))
            .OrderBy(memo => memo.PositionSeconds)
            .ThenBy(memo => memo.CreatedAt);
    }
}
