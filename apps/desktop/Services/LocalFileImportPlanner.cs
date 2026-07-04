using System.Text.RegularExpressions;

namespace Audixa.Desktop.Services;

public sealed record LocalFileImportTrack(
    string Path,
    int DiscNumber,
    int TrackNumber,
    string Title);

public static partial class LocalFileImportPlanner
{
    public static IReadOnlyList<LocalFileImportTrack> CreateTrackPlan(string sourcePath, IEnumerable<string> audioFiles)
    {
        var orderedFiles = audioFiles
            .OrderBy(path => path, StringComparer.CurrentCultureIgnoreCase)
            .ToList();
        var planned = orderedFiles
            .Select((path, index) => CreateTrack(sourcePath, path, index + 1))
            .ToList();

        if (!planned.Any(track => track.DiscFolder is not null))
        {
            return planned
                .Select((track, index) => new LocalFileImportTrack(
                    track.Path,
                    1,
                    index + 1,
                    track.BaseTitle))
                .ToList();
        }

        var fallbackTrackNumbers = new Dictionary<int, int>();
        return planned
            .OrderBy(track => track.DiscNumber)
            .ThenBy(track => track.ParsedTrackNumber ?? int.MaxValue)
            .ThenBy(track => track.Path, StringComparer.CurrentCultureIgnoreCase)
            .Select(track =>
            {
                var nextTrackNumber = fallbackTrackNumbers.GetValueOrDefault(track.DiscNumber, 1);
                var trackNumber = track.ParsedTrackNumber ?? nextTrackNumber;
                fallbackTrackNumbers[track.DiscNumber] = Math.Max(nextTrackNumber + 1, trackNumber + 1);

                return new LocalFileImportTrack(
                    track.Path,
                    track.DiscNumber,
                    trackNumber,
                    track.BaseTitle);
            })
            .ToList();
    }

    private static PlannedTrack CreateTrack(string sourcePath, string path, int fallbackTrackNumber)
    {
        var baseTitle = Path.GetFileNameWithoutExtension(path);
        var discFolder = FindDiscFolder(sourcePath, path);
        var discNumber = discFolder?.Number ?? 1;
        var parsedTrackNumber = discFolder is null ? null : ParseLeadingTrackNumber(baseTitle);

        return new PlannedTrack(
            path,
            discFolder,
            discNumber,
            parsedTrackNumber ?? fallbackTrackNumber,
            parsedTrackNumber,
            baseTitle);
    }

    private static DiscFolder? FindDiscFolder(string sourcePath, string path)
    {
        var relativePath = Path.GetRelativePath(sourcePath, path);
        var segments = relativePath.Split(
            [Path.DirectorySeparatorChar, Path.AltDirectorySeparatorChar],
            StringSplitOptions.RemoveEmptyEntries);

        return segments
            .Take(Math.Max(0, segments.Length - 1))
            .Select(ParseDiscFolder)
            .OfType<DiscFolder>()
            .LastOrDefault();
    }

    private static DiscFolder? ParseDiscFolder(string segment)
    {
        var match = DiscFolderRegex().Match(segment.Trim());
        if (!match.Success || !int.TryParse(match.Groups["number"].Value, out var number) || number <= 0)
        {
            return null;
        }

        return new DiscFolder(number);
    }

    private static int? ParseLeadingTrackNumber(string title)
    {
        var match = TrackNumberRegex().Match(title.Trim());
        return match.Success && int.TryParse(match.Groups["number"].Value, out var number) && number > 0
            ? number
            : null;
    }

    [GeneratedRegex(@"^(?:disc|disk|cd|ディスク)[\s_.-]*(?<number>\d{1,3})$", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant)]
    private static partial Regex DiscFolderRegex();

    [GeneratedRegex(@"^(?<number>\d{1,3})(?:[\s_.-]|$)", RegexOptions.CultureInvariant)]
    private static partial Regex TrackNumberRegex();

    private sealed record DiscFolder(int Number);

    private sealed record PlannedTrack(
        string Path,
        DiscFolder? DiscFolder,
        int DiscNumber,
        int FallbackTrackNumber,
        int? ParsedTrackNumber,
        string BaseTitle);
}
