using System.Text.RegularExpressions;
using System.Text.Json;
using Audixa.Desktop.Models;

namespace Audixa.Desktop.Services;

public sealed record StoreWorkReference(
    string SourceKind,
    string ExternalWorkId,
    Uri WorkUrl);

public sealed record StoreCreator(
    string Name,
    string Role);

public sealed record StoreAssetCandidate(
    string Kind,
    Uri Uri,
    string? FileName,
    long? ByteLength);

public sealed record StoreWorkMetadata(
    string SourceKind,
    string ExternalWorkId,
    Uri WorkUrl,
    string Title,
    string? OriginalTitle,
    IReadOnlyList<StoreCreator> Creators,
    string WorkKind,
    IReadOnlyList<string> Tags,
    int? ReleaseYear,
    Uri? CoverImageUri,
    IReadOnlyList<StoreAssetCandidate> AssetCandidates);

public static partial class StoreImportUrlClassifier
{
    public static bool TryClassify(Uri uri, out StoreWorkReference reference)
    {
        reference = default!;
        var host = uri.Host.ToLowerInvariant();
        if (host.EndsWith("dlsite.com", StringComparison.OrdinalIgnoreCase))
        {
            var workId = FindDlsiteWorkId(uri);
            if (workId is null)
            {
                return false;
            }

            reference = new StoreWorkReference("dlsite", workId, StripQueryAndFragment(uri));
            return true;
        }

        if (host.EndsWith("dmm.com", StringComparison.OrdinalIgnoreCase) ||
            host.EndsWith("dmm.co.jp", StringComparison.OrdinalIgnoreCase) ||
            host.EndsWith("fanza.jp", StringComparison.OrdinalIgnoreCase))
        {
            var workId = FindDmmWorkId(uri);
            if (workId is null)
            {
                return false;
            }

            reference = new StoreWorkReference("dmm", workId, StripQueryAndFragment(uri));
            return true;
        }

        return false;
    }

    private static string? FindDlsiteWorkId(Uri uri)
    {
        var haystack = Uri.UnescapeDataString(uri.AbsoluteUri);
        var match = DlsiteWorkIdRegex().Match(haystack);
        return match.Success ? match.Groups[1].Value.ToUpperInvariant() : null;
    }

    private static string? FindDmmWorkId(Uri uri)
    {
        foreach (var key in new[] { "cid", "content_id", "product_id" })
        {
            var value = GetQueryValue(uri, key);
            if (!string.IsNullOrWhiteSpace(value))
            {
                return NormalizeDmmWorkId(value);
            }
        }

        var haystack = Uri.UnescapeDataString(uri.AbsoluteUri);
        var match = DmmWorkIdRegex().Match(haystack);
        if (!match.Success)
        {
            return null;
        }

        var valueFromQueryShape = match.Groups[1].Value;
        var valueFromPathShape = match.Groups[2].Value;
        return NormalizeDmmWorkId(string.IsNullOrWhiteSpace(valueFromQueryShape) ? valueFromPathShape : valueFromQueryShape);
    }

    private static string? GetQueryValue(Uri uri, string key)
    {
        var query = uri.Query.TrimStart('?');
        if (query.Length == 0)
        {
            return null;
        }

        foreach (var pair in query.Split('&', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries))
        {
            var parts = pair.Split('=', 2);
            var name = Uri.UnescapeDataString(parts[0]);
            if (!string.Equals(name, key, StringComparison.OrdinalIgnoreCase))
            {
                continue;
            }

            return parts.Length == 1 ? "" : Uri.UnescapeDataString(parts[1].Replace('+', ' '));
        }

        return null;
    }

    private static string NormalizeDmmWorkId(string value)
    {
        return value.Trim().Trim('/', '?', '&').ToLowerInvariant();
    }

    private static Uri StripQueryAndFragment(Uri uri)
    {
        return new UriBuilder(uri)
        {
            Query = "",
            Fragment = ""
        }.Uri;
    }

    [GeneratedRegex(@"\b([RBV]J\d{6,}|RE\d{6,})\b", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant)]
    private static partial Regex DlsiteWorkIdRegex();

    [GeneratedRegex(@"(?:cid|content_id|product_id)=([^/?&#]+)|/(?:detail|product)/=/(?:cid|content_id|product_id)=([^/?&#]+)", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant)]
    private static partial Regex DmmWorkIdRegex();
}

public static class DlsiteAudioExportParser
{
    public static IReadOnlyList<StoreWorkMetadata> Parse(string json)
    {
        using var document = JsonDocument.Parse(json);
        if (!document.RootElement.TryGetProperty("works", out var worksElement) ||
            worksElement.ValueKind != JsonValueKind.Array)
        {
            return [];
        }

        return worksElement.EnumerateArray()
            .Select(ParseWork)
            .Where(work => work is not null)
            .Select(work => work!)
            .ToList();
    }

    public static LibraryWork ToLibraryWork(StoreWorkMetadata metadata, DateTimeOffset importedAt)
    {
        var creators = metadata.Creators
            .Where(creator => !string.IsNullOrWhiteSpace(creator.Name))
            .Select(creator => new LibraryCreator { Name = creator.Name.Trim() })
            .ToList();
        if (creators.Count == 0)
        {
            creators.Add(new LibraryCreator { Name = "不明なクリエイター" });
        }

        var tags = metadata.Tags
            .Append(metadata.SourceKind)
            .Append(metadata.WorkKind)
            .Where(tag => !string.IsNullOrWhiteSpace(tag))
            .Select(tag => tag.Trim())
            .Distinct(StringComparer.CurrentCultureIgnoreCase)
            .OrderBy(tag => tag, StringComparer.CurrentCultureIgnoreCase)
            .ToList();

        return new LibraryWork
        {
            Id = CreateLibraryWorkId(metadata.SourceKind, metadata.ExternalWorkId),
            WorkTitle = string.IsNullOrWhiteSpace(metadata.Title) ? metadata.ExternalWorkId : metadata.Title.Trim(),
            WorkKind = NormalizeWorkKind(metadata.WorkKind),
            CreatorName = string.Join(" / ", creators.Select(creator => creator.Name)),
            Creators = [.. creators],
            SearchAliases = [metadata.ExternalWorkId, metadata.WorkUrl.AbsoluteUri],
            Tags = [.. tags],
            SourceKind = metadata.SourceKind,
            Year = metadata.ReleaseYear,
            ImportedAt = importedAt,
            Tracks = []
        };
    }

    public static string CreateLibraryWorkId(string sourceKind, string externalWorkId)
    {
        return "work_" + NormalizeId($"{sourceKind}_{externalWorkId}");
    }

    public static string CreateLibraryTrackId(string sourceKind, string externalWorkId, int trackNumber)
    {
        return "track_" + NormalizeId($"{sourceKind}_{externalWorkId}_{trackNumber:000}");
    }

    private static StoreWorkMetadata? ParseWork(JsonElement element)
    {
        var sourceKind = GetString(element, "sourceKind") ?? "dlsite";
        var externalWorkId = GetString(element, "externalWorkId");
        var workUrl = GetUri(element, "workUrl");
        var title = GetString(element, "title");
        if (string.IsNullOrWhiteSpace(externalWorkId) || workUrl is null || string.IsNullOrWhiteSpace(title))
        {
            return null;
        }

        return new StoreWorkMetadata(
            sourceKind,
            externalWorkId,
            workUrl,
            title,
            null,
            ParseCreators(element),
            NormalizeWorkKind(GetString(element, "workKind")),
            ParseStringArray(element, "tags"),
            GetInt32(element, "releaseYear"),
            GetUri(element, "coverImageUri"),
            []);
    }

    private static IReadOnlyList<StoreCreator> ParseCreators(JsonElement element)
    {
        if (!element.TryGetProperty("creators", out var creatorsElement) ||
            creatorsElement.ValueKind != JsonValueKind.Array)
        {
            return [];
        }

        return creatorsElement.EnumerateArray()
            .Select(creator => new StoreCreator(
                GetString(creator, "name") ?? "",
                GetString(creator, "role") ?? "creator"))
            .Where(creator => !string.IsNullOrWhiteSpace(creator.Name))
            .ToList();
    }

    private static IReadOnlyList<string> ParseStringArray(JsonElement element, string propertyName)
    {
        if (!element.TryGetProperty(propertyName, out var arrayElement) ||
            arrayElement.ValueKind != JsonValueKind.Array)
        {
            return [];
        }

        return arrayElement.EnumerateArray()
            .Where(item => item.ValueKind == JsonValueKind.String)
            .Select(item => item.GetString())
            .Where(value => !string.IsNullOrWhiteSpace(value))
            .Select(value => value!)
            .ToList();
    }

    private static string NormalizeWorkKind(string? value)
    {
        return value is "music" or "spoken_word" or "drama" or "asmr" or "audiobook" or "sound_effect"
            ? value
            : "other";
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

    private static Uri? GetUri(JsonElement element, string propertyName)
    {
        var value = GetString(element, propertyName);
        return Uri.TryCreate(value, UriKind.Absolute, out var uri) ? uri : null;
    }

    private static string? GetString(JsonElement element, string propertyName)
    {
        return element.TryGetProperty(propertyName, out var value) && value.ValueKind == JsonValueKind.String
            ? value.GetString()
            : null;
    }

    private static int? GetInt32(JsonElement element, string propertyName)
    {
        if (!element.TryGetProperty(propertyName, out var value))
        {
            return null;
        }

        return value.ValueKind switch
        {
            JsonValueKind.Number when value.TryGetInt32(out var number) => number,
            JsonValueKind.String when int.TryParse(value.GetString(), out var number) => number,
            _ => null
        };
    }
}
