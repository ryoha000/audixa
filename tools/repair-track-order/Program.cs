using System.Text;
using System.Text.Json;
using Audixa.Desktop.Models;
using Audixa.Desktop.Services;

Console.OutputEncoding = Encoding.UTF8;

var apply = false;
string? explicitPath = null;
var workFilters = new List<string>();
for (var index = 0; index < args.Length; index++)
{
    if (args[index] == "--apply")
    {
        apply = true;
        continue;
    }

    if (args[index] == "--work" && index + 1 < args.Length)
    {
        workFilters.Add(args[index + 1]);
        index++;
        continue;
    }

    if (!args[index].StartsWith("--", StringComparison.Ordinal) && explicitPath is null)
    {
        explicitPath = args[index];
    }
}

var dataRoot = Environment.GetEnvironmentVariable("AUDIXA_DATA_ROOT");
var libraryPath = explicitPath
    ?? (string.IsNullOrWhiteSpace(dataRoot) ? null : Path.Combine(dataRoot, "library.json"))
    ?? Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Audixa", "library.json");

if (!File.Exists(libraryPath))
{
    Console.Error.WriteLine($"library.json not found: {libraryPath}");
    return 1;
}

var serializerOptions = new JsonSerializerOptions
{
    WriteIndented = true,
    PropertyNamingPolicy = JsonNamingPolicy.CamelCase
};

var works = JsonSerializer.Deserialize<List<LibraryWork>>(await File.ReadAllTextAsync(libraryPath), serializerOptions) ?? [];

var changedWorkCount = 0;
var changedTrackCount = 0;
foreach (var work in works)
{
    if (workFilters.Count > 0 &&
        !workFilters.Any(filter =>
            string.Equals(work.Id, filter, StringComparison.OrdinalIgnoreCase) ||
            (work.WorkTitle?.Contains(filter, StringComparison.Ordinal) ?? false)))
    {
        continue;
    }

    var workChanged = false;
    foreach (var discGroup in work.Tracks.GroupBy(track => track.DiscNumber).OrderBy(group => group.Key))
    {
        var tracks = discGroup.ToList();
        var numberKeys = tracks.Select(track => GetLeadingNumberKey(track.Title)).ToList();
        if (tracks.Count < 2 ||
            numberKeys.Any(key => key is null) ||
            numberKeys.Distinct(StringComparer.Ordinal).Count() != tracks.Count)
        {
            continue;
        }

        var ordered = tracks
            .OrderBy(track => track.Title, NaturalStringComparer.Instance)
            .ThenBy(track => track.TrackNumber)
            .ToList();

        var discChanged = false;
        for (var index = 0; index < ordered.Count; index++)
        {
            if (ordered[index].TrackNumber != index + 1)
            {
                discChanged = true;
            }
        }

        if (!discChanged)
        {
            continue;
        }

        workChanged = true;
        changedTrackCount += ordered.Count;
        Console.WriteLine($"WORK {work.WorkTitle}");
        Console.WriteLine($"  id={work.Id} source={work.SourceKind} disc={discGroup.Key}");
        for (var index = 0; index < ordered.Count; index++)
        {
            var track = ordered[index];
            Console.WriteLine($"  {index + 1:D2} (was {track.TrackNumber:D2})  {track.Title}");
        }

        if (apply)
        {
            for (var index = 0; index < ordered.Count; index++)
            {
                ordered[index].TrackNumber = index + 1;
            }
        }
    }

    if (workChanged)
    {
        changedWorkCount++;
    }
}

Console.WriteLine();
Console.WriteLine(apply
    ? $"APPLIED: reordered {changedTrackCount} tracks across {changedWorkCount} works."
    : $"DRY RUN: would reorder {changedTrackCount} tracks across {changedWorkCount} works. Re-run with --apply to write.");

if (!apply || changedWorkCount == 0)
{
    return 0;
}

var timestamp = DateTimeOffset.Now.ToString("yyyyMMdd-HHmmss");
var backupPath = $"{libraryPath}.bak-before-track-order-repair-{timestamp}";
File.Copy(libraryPath, backupPath, overwrite: true);
Console.WriteLine($"backup: {backupPath}");

var tempPath = libraryPath + ".tmp";
await File.WriteAllTextAsync(tempPath, JsonSerializer.Serialize(works, serializerOptions));
File.Move(tempPath, libraryPath, overwrite: true);
Console.WriteLine($"wrote: {libraryPath}");
return 0;

static string? GetLeadingNumberKey(string? title)
{
    if (string.IsNullOrWhiteSpace(title))
    {
        return null;
    }

    var end = 0;
    while (end < title.Length && char.IsAsciiDigit(title[end]))
    {
        end++;
    }

    if (end == 0)
    {
        return null;
    }

    var significant = title[..end].TrimStart('0');
    return significant.Length == 0 ? "0" : significant;
}
