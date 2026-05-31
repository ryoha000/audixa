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

    public string ReleasesPath => Path.Combine(RootPath, "Releases");

    private string LibraryPath => Path.Combine(RootPath, "library.json");

    public async Task<ObservableCollection<LibraryRelease>> LoadAsync(CancellationToken cancellationToken = default)
    {
        Directory.CreateDirectory(RootPath);
        Directory.CreateDirectory(ReleasesPath);

        if (!File.Exists(LibraryPath))
        {
            return [];
        }

        await using var stream = File.OpenRead(LibraryPath);
        var releases = await JsonSerializer.DeserializeAsync<List<LibraryRelease>>(
            stream,
            SerializerOptions,
            cancellationToken);

        return new ObservableCollection<LibraryRelease>(
            (releases ?? [])
            .Select(NormalizeRelease)
            .OrderByDescending(release => release.ImportedAt)
            .ThenBy(release => release.ReleaseTitle, StringComparer.CurrentCultureIgnoreCase));
    }

    public async Task SaveAsync(IEnumerable<LibraryRelease> releases, CancellationToken cancellationToken = default)
    {
        Directory.CreateDirectory(RootPath);
        Directory.CreateDirectory(ReleasesPath);

        var tempPath = LibraryPath + ".tmp";
        await using (var stream = File.Create(tempPath))
        {
            await JsonSerializer.SerializeAsync(
                stream,
                releases.OrderByDescending(release => release.ImportedAt).ToList(),
                SerializerOptions,
                cancellationToken);
        }

        File.Move(tempPath, LibraryPath, overwrite: true);
        await _contractCatalogExporter.ExportAsync(RootPath, releases.Select(NormalizeRelease), cancellationToken);
    }

    public string CreateReleaseDirectory(string releaseId)
    {
        var path = Path.Combine(ReleasesPath, releaseId);
        Directory.CreateDirectory(path);
        return path;
    }

    public string GetReleaseDirectory(string releaseId)
    {
        return Path.Combine(ReleasesPath, releaseId);
    }

    private static LibraryRelease NormalizeRelease(LibraryRelease release)
    {
        if (string.IsNullOrWhiteSpace(release.WorkKind))
        {
            release.WorkKind = "other";
        }

        release.Tags = new ObservableCollection<string>(NormalizeTags(release.Tags ?? []));
        release.SearchAliases = new ObservableCollection<string>(NormalizeAliases(release.SearchAliases ?? []));
        release.Description = release.Description?.Trim() ?? "";
        release.Creators ??= [];
        release.Assets ??= [];
        release.Tracks ??= [];
        release.PlaybackHistory = new ObservableCollection<LibraryPlaybackEvent>(
            NormalizePlaybackEvents(release.PlaybackHistory ?? [], release.Tracks));
        release.Bookmarks = new ObservableCollection<LibraryBookmark>(
            NormalizeBookmarks(release.Bookmarks ?? [], release.Tracks));
        release.Memos = new ObservableCollection<LibraryMemo>(
            NormalizeMemos(release.Memos ?? [], release.Tracks));

        if (release.Creators.Count == 0 && !string.IsNullOrWhiteSpace(release.CreatorName))
        {
            release.Creators.Add(new LibraryCreator
            {
                Name = release.CreatorName.Trim(),
                Roles = ["other"]
            });
        }

        foreach (var creator in release.Creators)
        {
            if (string.IsNullOrWhiteSpace(creator.Id))
            {
                creator.Id = "creator_" + Guid.NewGuid().ToString("n");
            }

            creator.Name = string.IsNullOrWhiteSpace(creator.Name) ? "Unknown creator" : creator.Name.Trim();
            creator.Roles = new ObservableCollection<string>(NormalizeRoles(creator.Roles ?? []));
        }

        foreach (var asset in release.Assets)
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

        release.CreatorName = release.Creators.Count == 0
            ? string.IsNullOrWhiteSpace(release.CreatorName) ? "Unknown creator" : release.CreatorName.Trim()
            : string.Join(" / ", release.Creators.Select(creator => creator.Name));

        foreach (var track in release.Tracks)
        {
            NormalizeTrack(track);
        }

        return release;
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
        track.Description = track.Description?.Trim() ?? "";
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

    private static IEnumerable<string> NormalizeRoles(IEnumerable<string> roles)
    {
        var normalized = roles
            .Select(role => role.Trim())
            .Where(role => role.Length > 0)
            .Distinct(StringComparer.OrdinalIgnoreCase)
            .ToList();

        return normalized.Count == 0 ? ["other"] : normalized;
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
