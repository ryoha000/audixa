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
}
