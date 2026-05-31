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
        release.Creators ??= [];
        release.Assets ??= [];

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

        return release;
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
}
