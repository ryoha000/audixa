using System.Globalization;
using System.Net;
using System.Text;
using System.Text.Json;

namespace Audixa.Desktop.Services;

public sealed class ExternalMetadataSearchService
{
    private static readonly Uri DefaultBangumiBaseUri = new("https://api.bgm.tv/");
    private static readonly Uri DefaultVgmdbBaseUri = new("https://vgmdb.info/");

    private readonly HttpClient _httpClient;
    private readonly Uri _bangumiBaseUri;
    private readonly Uri _vgmdbBaseUri;

    public ExternalMetadataSearchService(
        HttpClient? httpClient = null,
        Uri? bangumiBaseUri = null,
        Uri? vgmdbBaseUri = null)
    {
        _httpClient = httpClient ?? new HttpClient();
        _bangumiBaseUri = bangumiBaseUri ?? DefaultBangumiBaseUri;
        _vgmdbBaseUri = vgmdbBaseUri ?? DefaultVgmdbBaseUri;

        if (!_httpClient.DefaultRequestHeaders.UserAgent.Any())
        {
            _httpClient.DefaultRequestHeaders.UserAgent.ParseAdd("Audixa/0.1 (local metadata search)");
        }
    }

    public async Task<IReadOnlyList<DiscMetadataCandidate>> SearchAsync(
        string keyword,
        CdTableOfContents toc,
        IProgress<string>? progress = null,
        CancellationToken cancellationToken = default)
    {
        if (string.IsNullOrWhiteSpace(keyword))
        {
            return [];
        }

        var candidates = new List<DiscMetadataCandidate>();
        progress?.Report("Bangumiを検索中");
        candidates.AddRange(await SearchBangumiAsync(keyword, toc, cancellationToken));
        progress?.Report("VGMdbを検索中");
        candidates.AddRange(await SearchVgmdbAsync(keyword, cancellationToken));
        progress?.Report("候補を整理中");

        return candidates
            .GroupBy(candidate => $"{candidate.Metadata.Source}:{candidate.Metadata.SourceId}", StringComparer.OrdinalIgnoreCase)
            .Select(group => group.OrderByDescending(candidate => candidate.Score).First())
            .OrderByDescending(candidate => candidate.Score)
            .ThenBy(candidate => candidate.Metadata.ReleaseTitle, StringComparer.CurrentCultureIgnoreCase)
            .ToList();
    }

    private async Task<IReadOnlyList<DiscMetadataCandidate>> SearchBangumiAsync(
        string keyword,
        CdTableOfContents toc,
        CancellationToken cancellationToken)
    {
        try
        {
            var searchUri = new Uri(_bangumiBaseUri, "v0/search/subjects?limit=8");
            using var content = new StringContent(
                JsonSerializer.Serialize(new
                {
                    keyword,
                    filter = new
                    {
                        type = new[] { 3 }
                    }
                }),
                Encoding.UTF8,
                "application/json");
            using var response = await _httpClient.PostAsync(searchUri, content, cancellationToken);
            if (!response.IsSuccessStatusCode)
            {
                return [];
            }

            await using var stream = await response.Content.ReadAsStreamAsync(cancellationToken);
            using var document = await JsonDocument.ParseAsync(stream, cancellationToken: cancellationToken);
            if (!TryGetArray(document.RootElement, "data", out var data))
            {
                return [];
            }

            var ids = data.EnumerateArray()
                .Select(item => GetInt32(item, "id"))
                .Where(id => id is not null)
                .Select(id => id!.Value)
                .Distinct()
                .Take(5)
                .ToList();

            var candidates = new List<DiscMetadataCandidate>();
            foreach (var id in ids)
            {
                var candidate = await LookupBangumiSubjectAsync(id, toc, cancellationToken);
                if (candidate is not null)
                {
                    candidates.Add(candidate);
                }
            }

            return candidates;
        }
        catch (HttpRequestException)
        {
            return [];
        }
        catch (JsonException)
        {
            return [];
        }
        catch (TaskCanceledException)
        {
            return [];
        }
    }

    private async Task<DiscMetadataCandidate?> LookupBangumiSubjectAsync(
        int id,
        CdTableOfContents toc,
        CancellationToken cancellationToken)
    {
        using var detailResponse = await _httpClient.GetAsync(new Uri(_bangumiBaseUri, $"v0/subjects/{id}"), cancellationToken);
        if (!detailResponse.IsSuccessStatusCode)
        {
            return null;
        }

        await using var detailStream = await detailResponse.Content.ReadAsStreamAsync(cancellationToken);
        using var detailDocument = await JsonDocument.ParseAsync(detailStream, cancellationToken: cancellationToken);
        var root = detailDocument.RootElement;
        if (GetInt32(root, "type") is not 3)
        {
            return null;
        }

        var title = NormalizeRequired(GetString(root, "name"), "Untitled release");
        var infobox = ReadBangumiInfobox(root);
        var releaseTitle = ChooseBangumiReleaseTitle(title, infobox);
        var creatorName = NormalizeRequired(GetFirstInfoboxValue(infobox, "艺术家", "アーティスト", "artist"), "Unknown creator");
        var discTotal = ParsePositiveInt(GetFirstInfoboxValue(infobox, "碟片数量", "ディスク枚数", "disc count")) ?? 1;
        var releaseYear = ParseYear(GetString(root, "date"));
        var tracks = await LookupBangumiTracksAsync(id, toc, cancellationToken);

        var metadata = new DiscMetadata(
            "Bangumi",
            id.ToString(CultureInfo.InvariantCulture),
            releaseTitle,
            releaseTitle,
            creatorName,
            "CD",
            "Anime",
            releaseYear,
            null,
            1,
            discTotal,
            tracks)
        {
            CoverImages = ParseBangumiCoverImages(root)
        };

        return new DiscMetadataCandidate(
            metadata,
            ScoreExternalCandidate(releaseTitle, creatorName, tracks, toc),
            IsDefault: false,
            "Bangumi検索候補");
    }

    private async Task<IReadOnlyList<TrackMetadata>> LookupBangumiTracksAsync(
        int subjectId,
        CdTableOfContents toc,
        CancellationToken cancellationToken)
    {
        using var response = await _httpClient.GetAsync(
            new Uri(_bangumiBaseUri, $"v0/episodes?subject_id={subjectId.ToString(CultureInfo.InvariantCulture)}&limit=100"),
            cancellationToken);
        if (!response.IsSuccessStatusCode)
        {
            return [];
        }

        await using var stream = await response.Content.ReadAsStreamAsync(cancellationToken);
        using var document = await JsonDocument.ParseAsync(stream, cancellationToken: cancellationToken);
        if (!TryGetArray(document.RootElement, "data", out var data))
        {
            return [];
        }

        var tracks = data.EnumerateArray()
            .Select(item =>
            {
                var trackNumber = GetInt32(item, "sort") ?? GetInt32(item, "ep");
                if (trackNumber is null || trackNumber <= 0)
                {
                    return null;
                }

                var duration = GetInt32(item, "duration_seconds");
                return new TrackMetadata(
                    GetInt32(item, "disc") ?? 1,
                    trackNumber.Value,
                    NormalizeRequired(GetString(item, "name"), $"Track {trackNumber.Value:00}"),
                    string.Empty,
                    duration is > 0 ? duration : null);
            })
            .Where(track => track is not null)
            .Select(track => track!)
            .OrderBy(track => track.DiscNumber)
            .ThenBy(track => track.TrackNumber)
            .ToList();

        return tracks.Count == toc.TrackCount ? tracks : [];
    }

    private async Task<IReadOnlyList<DiscMetadataCandidate>> SearchVgmdbAsync(
        string keyword,
        CancellationToken cancellationToken)
    {
        try
        {
            var uri = new Uri(_vgmdbBaseUri, $"search/albums/{Uri.EscapeDataString(keyword)}?format=json");
            using var response = await _httpClient.GetAsync(uri, cancellationToken);
            if (!response.IsSuccessStatusCode)
            {
                return [];
            }

            await using var stream = await response.Content.ReadAsStreamAsync(cancellationToken);
            using var document = await JsonDocument.ParseAsync(stream, cancellationToken: cancellationToken);
            if (!TryGetArray(document.RootElement, "albums", out var albums))
            {
                return [];
            }

            return albums.EnumerateArray()
                .Select(ParseVgmdbSearchCandidate)
                .Where(candidate => candidate is not null)
                .Select(candidate => candidate!)
                .Take(8)
                .ToList();
        }
        catch (HttpRequestException)
        {
            return [];
        }
        catch (JsonException)
        {
            return [];
        }
        catch (TaskCanceledException)
        {
            return [];
        }
    }

    private static DiscMetadataCandidate? ParseVgmdbSearchCandidate(JsonElement album)
    {
        var sourceId = GetString(album, "link")?.Split('/').LastOrDefault();
        if (string.IsNullOrWhiteSpace(sourceId))
        {
            return null;
        }

        var title = GetVgmdbTitle(album);
        if (string.IsNullOrWhiteSpace(title))
        {
            return null;
        }

        var creatorName = ExtractCreatorFromTitle(title) ?? "Unknown creator";
        var releaseTitle = StripCreatorSuffix(title);
        var metadata = new DiscMetadata(
            "VGMdb",
            sourceId,
            releaseTitle,
            releaseTitle,
            creatorName,
            "CD",
            GetString(album, "type"),
            ParseYear(GetString(album, "release_date")),
            null,
            1,
            1,
            [])
        {
            CoverImages = ParseVgmdbCoverImages(album)
        };

        return new DiscMetadataCandidate(
            metadata,
            300,
            IsDefault: false,
            "VGMdb検索候補");
    }

    private static int ScoreExternalCandidate(
        string releaseTitle,
        string creatorName,
        IReadOnlyList<TrackMetadata> tracks,
        CdTableOfContents toc)
    {
        var score = 200;
        if (!string.Equals(releaseTitle, "Untitled release", StringComparison.OrdinalIgnoreCase))
        {
            score += 50;
        }

        if (!string.Equals(creatorName, "Unknown creator", StringComparison.OrdinalIgnoreCase))
        {
            score += 30;
        }

        if (tracks.Count == toc.TrackCount)
        {
            score += 80;
        }

        return score;
    }

    private static Dictionary<string, List<string>> ReadBangumiInfobox(JsonElement root)
    {
        var values = new Dictionary<string, List<string>>(StringComparer.OrdinalIgnoreCase);
        if (!TryGetArray(root, "infobox", out var infobox))
        {
            return values;
        }

        foreach (var item in infobox.EnumerateArray())
        {
            var key = GetString(item, "key");
            if (string.IsNullOrWhiteSpace(key) || !item.TryGetProperty("value", out var value))
            {
                continue;
            }

            values[key] = ReadBangumiValue(value);
        }

        return values;
    }

    private static List<string> ReadBangumiValue(JsonElement value)
    {
        if (value.ValueKind == JsonValueKind.String)
        {
            return string.IsNullOrWhiteSpace(value.GetString()) ? [] : [value.GetString()!];
        }

        if (value.ValueKind != JsonValueKind.Array)
        {
            return [];
        }

        return value.EnumerateArray()
            .Select(item =>
            {
                if (item.ValueKind == JsonValueKind.String)
                {
                    return item.GetString();
                }

                return item.ValueKind == JsonValueKind.Object && item.TryGetProperty("v", out var v) && v.ValueKind == JsonValueKind.String
                    ? v.GetString()
                    : null;
            })
            .Where(item => !string.IsNullOrWhiteSpace(item))
            .Select(item => item!)
            .ToList();
    }

    private static string ChooseBangumiReleaseTitle(string title, Dictionary<string, List<string>> infobox)
    {
        var aliases = GetInfoboxValues(infobox, "别名", "別名", "alias").ToList();
        var cdAlias = aliases.FirstOrDefault(alias => alias.Contains("CD", StringComparison.OrdinalIgnoreCase));
        return string.IsNullOrWhiteSpace(cdAlias) ? title : cdAlias;
    }

    private static string? GetFirstInfoboxValue(Dictionary<string, List<string>> infobox, params string[] keys)
    {
        return GetInfoboxValues(infobox, keys).FirstOrDefault();
    }

    private static IEnumerable<string> GetInfoboxValues(Dictionary<string, List<string>> infobox, params string[] keys)
    {
        foreach (var key in keys)
        {
            if (infobox.TryGetValue(key, out var values))
            {
                foreach (var value in values.Where(value => !string.IsNullOrWhiteSpace(value)))
                {
                    yield return value;
                }
            }
        }
    }

    private static string? GetVgmdbTitle(JsonElement album)
    {
        if (!TryGetObject(album, "titles", out var titles))
        {
            return null;
        }

        return GetString(titles, "ja") ??
            GetString(titles, "en") ??
            GetString(titles, "ja-latn");
    }

    private static IReadOnlyList<CoverArtImage> ParseBangumiCoverImages(JsonElement root)
    {
        if (!TryGetObject(root, "images", out var images))
        {
            return [];
        }

        var large = GetHttpsUri(GetString(images, "large"));
        var common = GetHttpsUri(GetString(images, "common"));
        var medium = GetHttpsUri(GetString(images, "medium"));
        var small = GetHttpsUri(GetString(images, "small"));
        var grid = GetHttpsUri(GetString(images, "grid"));
        var imageUri = large ?? common ?? medium ?? small ?? grid;
        if (imageUri is null)
        {
            return [];
        }

        return
        [
            new CoverArtImage(
                imageUri,
                Thumbnail250Uri: medium ?? small ?? grid,
                Thumbnail500Uri: common,
                Thumbnail1200Uri: large,
                IsFront: true,
                Types: ["Front"])
        ];
    }

    private static IReadOnlyList<CoverArtImage> ParseVgmdbCoverImages(JsonElement album)
    {
        var full = GetHttpsUri(GetString(album, "picture_full") ?? GetString(album, "picture"));
        var small = GetHttpsUri(GetString(album, "picture_small"));
        var thumb = GetHttpsUri(GetString(album, "picture_thumb"));
        var imageUri = full ?? small ?? thumb;
        if (imageUri is null)
        {
            return [];
        }

        return
        [
            new CoverArtImage(
                imageUri,
                Thumbnail250Uri: small ?? thumb,
                Thumbnail500Uri: null,
                Thumbnail1200Uri: full,
                IsFront: true,
                Types: ["Front"])
        ];
    }

    private static string StripCreatorSuffix(string title)
    {
        var separator = title.IndexOf(" / ", StringComparison.Ordinal);
        return separator <= 0 ? title : title[..separator].Trim();
    }

    private static string? ExtractCreatorFromTitle(string title)
    {
        var separator = title.IndexOf(" / ", StringComparison.Ordinal);
        return separator < 0 || separator + 3 >= title.Length ? null : title[(separator + 3)..].Trim();
    }

    private static string NormalizeRequired(string? value, string fallback)
    {
        return string.IsNullOrWhiteSpace(value) ? fallback : value.Trim();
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

    private static int? ParseYear(string? date)
    {
        return string.IsNullOrWhiteSpace(date) || date.Length < 4
            ? null
            : int.TryParse(date[..4], NumberStyles.None, CultureInfo.InvariantCulture, out var year) ? year : null;
    }

    private static int? ParsePositiveInt(string? value)
    {
        return int.TryParse(value, NumberStyles.Integer, CultureInfo.InvariantCulture, out var number) && number > 0
            ? number
            : null;
    }

    private static string? GetString(JsonElement element, string propertyName)
    {
        return element.ValueKind == JsonValueKind.Object &&
            element.TryGetProperty(propertyName, out var value) &&
            value.ValueKind == JsonValueKind.String
            ? value.GetString()
            : null;
    }

    private static int? GetInt32(JsonElement element, string propertyName)
    {
        if (element.ValueKind != JsonValueKind.Object || !element.TryGetProperty(propertyName, out var value))
        {
            return null;
        }

        return value.ValueKind switch
        {
            JsonValueKind.Number when value.TryGetInt32(out var number) => number,
            JsonValueKind.String when int.TryParse(value.GetString(), NumberStyles.Integer, CultureInfo.InvariantCulture, out var number) => number,
            _ => null
        };
    }

    private static bool TryGetArray(JsonElement element, string propertyName, out JsonElement value)
    {
        if (element.ValueKind == JsonValueKind.Object &&
            element.TryGetProperty(propertyName, out value) &&
            value.ValueKind == JsonValueKind.Array)
        {
            return true;
        }

        value = default;
        return false;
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
