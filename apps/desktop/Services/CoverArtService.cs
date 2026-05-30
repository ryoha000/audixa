using System.Net;
using System.Text.Json;

namespace Audixa.Desktop.Services;

public sealed record CoverArtImage(
    Uri ImageUri,
    Uri? Thumbnail250Uri,
    Uri? Thumbnail500Uri,
    Uri? Thumbnail1200Uri,
    bool IsFront,
    IReadOnlyList<string> Types)
{
    public Uri PreferredDisplayUri => Thumbnail500Uri ?? Thumbnail1200Uri ?? Thumbnail250Uri ?? ImageUri;
}

public sealed record CoverArtCandidate(
    CoverArtImage Image,
    string Source,
    int Score,
    bool IsDefault,
    string Reason)
{
    public override string ToString()
    {
        var marker = IsDefault ? "推奨: " : string.Empty;
        var types = Image.Types.Count == 0 ? "画像" : string.Join(", ", Image.Types);
        return $"{marker}{Source} / {types}";
    }
}

public sealed class CoverArtArchiveService
{
    private static readonly Uri DefaultBaseUri = new("https://coverartarchive.org/");

    private readonly HttpClient _httpClient;
    private readonly Uri _baseUri;

    public CoverArtArchiveService(HttpClient? httpClient = null, Uri? baseUri = null)
    {
        _httpClient = httpClient ?? new HttpClient();
        _baseUri = baseUri ?? DefaultBaseUri;

        if (!_httpClient.DefaultRequestHeaders.UserAgent.Any())
        {
            _httpClient.DefaultRequestHeaders.UserAgent.ParseAdd("Audixa/0.1 (https://github.com/audixa/audixa)");
        }
    }

    public async Task<CoverArtImage?> LookupAsync(
        string releaseId,
        string? releaseGroupId = null,
        CancellationToken cancellationToken = default)
    {
        var candidates = await LookupCandidatesAsync(releaseId, releaseGroupId, cancellationToken);
        return candidates.FirstOrDefault(candidate => candidate.IsDefault)?.Image;
    }

    public async Task<IReadOnlyList<CoverArtCandidate>> LookupCandidatesAsync(
        string releaseId,
        string? releaseGroupId = null,
        CancellationToken cancellationToken = default)
    {
        var candidates = new List<CoverArtCandidate>();
        if (!string.IsNullOrWhiteSpace(releaseId))
        {
            candidates.AddRange(await LookupEndpointAsync(
                BuildReleaseLookupUri(_baseUri, releaseId),
                "Cover Art Archive: release",
                sourcePriority: 100,
                cancellationToken));
        }

        if (!string.IsNullOrWhiteSpace(releaseGroupId))
        {
            candidates.AddRange(await LookupEndpointAsync(
                BuildReleaseGroupLookupUri(_baseUri, releaseGroupId),
                "Cover Art Archive: release group",
                sourcePriority: 50,
                cancellationToken));
        }

        return MarkDefaultCandidates(candidates);
    }

    public async Task<string> DownloadPreferredAsync(
        CoverArtImage image,
        string destinationDirectory,
        CancellationToken cancellationToken = default)
    {
        Directory.CreateDirectory(destinationDirectory);

        using var response = await _httpClient.GetAsync(image.PreferredDisplayUri, cancellationToken);
        response.EnsureSuccessStatusCode();

        var extension = GetExtension(response.Content.Headers.ContentType?.MediaType, image.PreferredDisplayUri);
        var path = Path.Combine(destinationDirectory, "cover" + extension);
        await using var output = File.Create(path);
        await response.Content.CopyToAsync(output, cancellationToken);
        return path;
    }

    public static Uri BuildReleaseLookupUri(Uri baseUri, string releaseId)
    {
        return new Uri(baseUri, $"release/{Uri.EscapeDataString(releaseId)}");
    }

    public static Uri BuildReleaseGroupLookupUri(Uri baseUri, string releaseGroupId)
    {
        return new Uri(baseUri, $"release-group/{Uri.EscapeDataString(releaseGroupId)}");
    }

    private async Task<IReadOnlyList<CoverArtCandidate>> LookupEndpointAsync(
        Uri uri,
        string source,
        int sourcePriority,
        CancellationToken cancellationToken)
    {
        using var response = await _httpClient.GetAsync(uri, cancellationToken);
        if (response.StatusCode == HttpStatusCode.NotFound)
        {
            return [];
        }

        response.EnsureSuccessStatusCode();
        await using var stream = await response.Content.ReadAsStreamAsync(cancellationToken);
        using var document = await JsonDocument.ParseAsync(stream, cancellationToken: cancellationToken);
        return CoverArtArchiveParser.ParseAll(document.RootElement)
            .Select(image => new CoverArtCandidate(
                image,
                source,
                ScoreImage(image, sourcePriority),
                IsDefault: false,
                Reason: image.IsFront || image.Types.Contains("Front", StringComparer.OrdinalIgnoreCase)
                    ? "フロント画像"
                    : "Cover Art Archive画像"))
            .ToList();
    }

    private static string GetExtension(string? mediaType, Uri uri)
    {
        return mediaType?.ToLowerInvariant() switch
        {
            "image/jpeg" => ".jpg",
            "image/png" => ".png",
            "image/webp" => ".webp",
            _ when uri.AbsolutePath.EndsWith(".png", StringComparison.OrdinalIgnoreCase) => ".png",
            _ when uri.AbsolutePath.EndsWith(".webp", StringComparison.OrdinalIgnoreCase) => ".webp",
            _ => ".jpg"
        };
    }

    private static int ScoreImage(CoverArtImage image, int sourcePriority)
    {
        var score = sourcePriority;
        if (image.IsFront)
        {
            score += 100;
        }

        if (image.Types.Contains("Front", StringComparer.OrdinalIgnoreCase))
        {
            score += 50;
        }

        if (image.Thumbnail500Uri is not null)
        {
            score += 10;
        }

        return score;
    }

    private static IReadOnlyList<CoverArtCandidate> MarkDefaultCandidates(IEnumerable<CoverArtCandidate> candidates)
    {
        var ordered = candidates
            .GroupBy(candidate => candidate.Image.ImageUri)
            .Select(group => group.OrderByDescending(candidate => candidate.Score).First())
            .OrderByDescending(candidate => candidate.Score)
            .ToList();
        if (ordered.Count == 0)
        {
            return [];
        }

        var best = ordered[0];
        return ordered
            .Select(candidate => candidate with { IsDefault = ReferenceEquals(candidate, best) })
            .ToList();
    }
}

public static class CoverArtArchiveParser
{
    public static CoverArtImage? ParsePreferred(JsonElement root)
    {
        var candidates = ParseAll(root);
        return candidates.FirstOrDefault(image => image.IsFront) ??
            candidates.FirstOrDefault(image => image.Types.Contains("Front", StringComparer.OrdinalIgnoreCase)) ??
            candidates.FirstOrDefault();
    }

    public static IReadOnlyList<CoverArtImage> ParseAll(JsonElement root)
    {
        if (!root.TryGetProperty("images", out var images) || images.ValueKind != JsonValueKind.Array)
        {
            return [];
        }

        return images.EnumerateArray()
            .Select(ParseImage)
            .Where(image => image is not null)
            .Cast<CoverArtImage>()
            .ToList();
    }

    private static CoverArtImage? ParseImage(JsonElement image)
    {
        var imageUri = GetHttpsUri(GetString(image, "image"));
        if (imageUri is null)
        {
            return null;
        }

        var types = GetStringArray(image, "types");
        TryGetObject(image, "thumbnails", out var thumbnails);

        return new CoverArtImage(
            imageUri,
            GetHttpsUri(GetString(thumbnails, "250")),
            GetHttpsUri(GetString(thumbnails, "500")),
            GetHttpsUri(GetString(thumbnails, "1200")),
            GetBool(image, "front"),
            types);
    }

    private static Uri? GetHttpsUri(string? value)
    {
        if (string.IsNullOrWhiteSpace(value) || !Uri.TryCreate(value, UriKind.Absolute, out var uri))
        {
            return null;
        }

        return uri.Scheme == Uri.UriSchemeHttp
            ? new UriBuilder(uri) { Scheme = Uri.UriSchemeHttps, Port = -1 }.Uri
            : uri;
    }

    private static IReadOnlyList<string> GetStringArray(JsonElement element, string propertyName)
    {
        if (!element.TryGetProperty(propertyName, out var value) || value.ValueKind != JsonValueKind.Array)
        {
            return [];
        }

        return value.EnumerateArray()
            .Where(item => item.ValueKind == JsonValueKind.String)
            .Select(item => item.GetString())
            .Where(item => !string.IsNullOrWhiteSpace(item))
            .Select(item => item!)
            .ToList();
    }

    private static string? GetString(JsonElement element, string propertyName)
    {
        return element.ValueKind == JsonValueKind.Object &&
            element.TryGetProperty(propertyName, out var value) &&
            value.ValueKind == JsonValueKind.String
            ? value.GetString()
            : null;
    }

    private static bool GetBool(JsonElement element, string propertyName)
    {
        return element.TryGetProperty(propertyName, out var value) &&
            value.ValueKind == JsonValueKind.True;
    }

    private static bool TryGetObject(JsonElement element, string propertyName, out JsonElement value)
    {
        if (element.ValueKind == JsonValueKind.Object &&
            element.TryGetProperty(propertyName, out value) &&
            value.ValueKind == JsonValueKind.Object)
        {
            return true;
        }

        value = default;
        return false;
    }
}
