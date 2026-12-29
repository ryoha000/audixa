using System.Collections.ObjectModel;
using System.Text.Json;
using Audixa.Desktop.Models;

namespace Audixa.Desktop.Services;

public enum MergeNumberingPolicy
{
    KeepNumbers,
    RenumberDiscs
}

public static class WorkMergeService
{
    private static readonly JsonSerializerOptions CloneJsonOptions = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase,
        PropertyNameCaseInsensitive = true
    };

    public static LibraryWork CreateMergedWork(
        LibraryWork target,
        IReadOnlyList<LibraryWork> sources,
        MergeNumberingPolicy numberingPolicy = MergeNumberingPolicy.KeepNumbers)
    {
        ArgumentNullException.ThrowIfNull(target);
        ArgumentNullException.ThrowIfNull(sources);

        var works = new[] { target }
            .Concat(sources)
            .DistinctBy(work => work.Id, StringComparer.OrdinalIgnoreCase)
            .ToList();

        if (works.Count != sources.Count + 1)
        {
            throw new InvalidOperationException("結合対象のWorkが重複しています。");
        }

        var clonedWorks = works.Select(CloneWork).ToList();
        var merged = clonedWorks[0];
        var allTracks = clonedWorks.SelectMany(work => work.Tracks).ToList();

        var duplicateTrackIds = allTracks
            .GroupBy(track => track.Id, StringComparer.OrdinalIgnoreCase)
            .Where(group => group.Count() > 1)
            .Select(group => group.Key)
            .ToList();
        if (duplicateTrackIds.Count > 0)
        {
            throw new InvalidOperationException(
                $"Track IDが重複しているため結合できません。{string.Join(", ", duplicateTrackIds)}");
        }

        foreach (var work in clonedWorks)
        {
            var duplicateSlotsInWork = work.Tracks
                .GroupBy(track => (track.DiscNumber, track.TrackNumber))
                .Where(group => group.Count() > 1)
                .Select(group => $"DISC {group.Key.DiscNumber}-{group.Key.TrackNumber:00}")
                .ToList();
            if (duplicateSlotsInWork.Count > 0)
            {
                throw new InvalidOperationException(
                    $"Work「{work.WorkTitle}」の中でDISC番号とTrack番号が重複しているため結合できません: {string.Join(", ", duplicateSlotsInWork.Take(8))}");
            }
        }

        var usedSlots = new HashSet<(int DiscNumber, int TrackNumber)>();
        var duplicateSlots = new List<string>();
        foreach (var (work, workIndex) in clonedWorks.Select((item, index) => (item, index)))
        {
            var discOffset = 0;
            if (workIndex > 0 && numberingPolicy == MergeNumberingPolicy.RenumberDiscs)
            {
                while (work.Tracks.Any(track => usedSlots.Contains((track.DiscNumber + discOffset, track.TrackNumber))))
                {
                    discOffset++;
                }
            }

            foreach (var track in work.Tracks)
            {
                track.DiscNumber += discOffset;
                if (!usedSlots.Add((track.DiscNumber, track.TrackNumber)))
                {
                    duplicateSlots.Add($"DISC {track.DiscNumber}-{track.TrackNumber:00}");
                }
            }
        }

        if (duplicateSlots.Count > 0)
        {
            throw new InvalidOperationException(
                $"DISC番号とTrack番号が重複しているため結合できません: {string.Join(", ", duplicateSlots.Distinct().Take(8))}");
        }

        merged.Tracks = new ObservableCollection<LibraryTrack>(
            allTracks
                .OrderBy(track => track.DiscNumber)
                .ThenBy(track => track.TrackNumber)
                .ThenBy(track => track.Id, StringComparer.OrdinalIgnoreCase));

        merged.Tags = new ObservableCollection<string>(
            clonedWorks
                .SelectMany(work => work.Tags)
                .Where(tag => !string.IsNullOrWhiteSpace(tag))
                .Select(tag => tag.Trim())
                .Distinct(StringComparer.CurrentCultureIgnoreCase));
        merged.SearchAliases = new ObservableCollection<string>(
            clonedWorks
                .SelectMany(work => work.SearchAliases)
                .Where(alias => !string.IsNullOrWhiteSpace(alias))
                .Select(alias => alias.Trim())
                .Distinct(StringComparer.CurrentCultureIgnoreCase));

        var creators = clonedWorks
            .SelectMany(GetCreators)
            .GroupBy(creator => creator.Name.Trim(), StringComparer.CurrentCultureIgnoreCase)
            .Select(group => group.First())
            .ToList();
        merged.Creators = new ObservableCollection<LibraryCreator>(creators);
        merged.CreatorName = creators.Count == 0
            ? merged.CreatorName
            : string.Join(" / ", creators.Select(creator => creator.Name));

        var coverPath = clonedWorks
            .Select(work => work.CoverAssetPath)
            .FirstOrDefault(path => !string.IsNullOrWhiteSpace(path));
        merged.CoverAssetPath = coverPath;
        merged.Assets = new ObservableCollection<LibraryAsset>(
            clonedWorks
                .SelectMany(work => work.Assets)
                .Where(asset => asset.Kind != "cover_image" ||
                    string.Equals(asset.Path, coverPath, StringComparison.OrdinalIgnoreCase))
                .GroupBy(asset => asset.Id, StringComparer.OrdinalIgnoreCase)
                .Select(group => group.First()));

        merged.ImportedAt = clonedWorks.Min(work => work.ImportedAt);
        merged.SourceDrive = clonedWorks
            .Select(work => work.SourceDrive)
            .FirstOrDefault(value => !string.IsNullOrWhiteSpace(value));
        merged.IsFavorite = clonedWorks.Any(work => work.IsFavorite);
        merged.PlayCount = clonedWorks.Sum(work => Math.Max(0, work.PlayCount));
        merged.SkipCount = clonedWorks.Sum(work => Math.Max(0, work.SkipCount));
        merged.LastSkippedAt = clonedWorks
            .Select(work => work.LastSkippedAt)
            .Where(value => value is not null)
            .Max();

        var latestPlayedWork = clonedWorks
            .Where(work => work.LastPlayedAt is not null)
            .OrderByDescending(work => work.LastPlayedAt)
            .FirstOrDefault();
        if (latestPlayedWork is null)
        {
            merged.LastPlayedAt = null;
            merged.LastPlayedTrackId = null;
            merged.PlaybackPositionSeconds = 0;
        }
        else
        {
            merged.LastPlayedAt = latestPlayedWork.LastPlayedAt;
            merged.LastPlayedTrackId = latestPlayedWork.LastPlayedTrackId;
            merged.PlaybackPositionSeconds = latestPlayedWork.PlaybackPositionSeconds;
        }

        merged.PlaybackHistory = new ObservableCollection<LibraryPlaybackEvent>(
            clonedWorks
                .SelectMany(work => work.PlaybackHistory)
                .GroupBy(item => item.Id, StringComparer.OrdinalIgnoreCase)
                .Select(group => group.First())
                .OrderByDescending(item => item.OccurredAt));
        merged.Bookmarks = new ObservableCollection<LibraryBookmark>(
            clonedWorks
                .SelectMany(work => work.Bookmarks)
                .GroupBy(item => item.Id, StringComparer.OrdinalIgnoreCase)
                .Select(group => group.First())
                .OrderByDescending(item => item.CreatedAt));

        return merged;
    }

    private static LibraryWork CloneWork(LibraryWork work)
    {
        var json = JsonSerializer.Serialize(work, CloneJsonOptions);
        return JsonSerializer.Deserialize<LibraryWork>(json, CloneJsonOptions)
            ?? throw new InvalidOperationException($"Workを複製できませんでした: {work.Id}");
    }

    private static IEnumerable<LibraryCreator> GetCreators(LibraryWork work)
    {
        if (work.Creators.Count > 0)
        {
            return work.Creators;
        }

        return string.IsNullOrWhiteSpace(work.CreatorName)
            ? []
            : [new LibraryCreator { Name = work.CreatorName.Trim() }];
    }
}
