namespace Audixa.Desktop.Services;

public sealed record LocalFileImportTrack(
    string Path,
    int DiscNumber,
    int TrackNumber,
    string Title,
    string ImportTitle);

public static partial class LocalFileImportPlanner
{
    public static IReadOnlyList<LocalFileImportTrack> CreateTrackPlan(string sourcePath, IEnumerable<string> audioFiles)
    {
        var orderedFiles = audioFiles
            .OrderBy(path => path, StringComparer.CurrentCultureIgnoreCase)
            .ToList();

        var folderIndexes = new Dictionary<string, int>(StringComparer.CurrentCultureIgnoreCase);
        return orderedFiles
            .Select((path, index) =>
            {
                var folderName = GetImportFolderName(sourcePath, path);
                var folderIndex = folderIndexes.GetValueOrDefault(folderName) + 1;
                folderIndexes[folderName] = folderIndex;

                return new LocalFileImportTrack(
                    path,
                    1,
                    index + 1,
                    Path.GetFileNameWithoutExtension(path),
                    $"{folderName}_{folderIndex:00}");
            })
            .ToList();
    }

    private static string GetImportFolderName(string sourcePath, string path)
    {
        var directoryName = Path.GetDirectoryName(path);
        var folderName = string.IsNullOrWhiteSpace(directoryName)
            ? null
            : Path.GetFileName(directoryName);
        if (!string.IsNullOrWhiteSpace(folderName))
        {
            return folderName;
        }

        folderName = Path.GetFileName(sourcePath.TrimEnd(Path.DirectorySeparatorChar, Path.AltDirectorySeparatorChar));
        return string.IsNullOrWhiteSpace(folderName) ? "folder" : folderName;
    }
}
