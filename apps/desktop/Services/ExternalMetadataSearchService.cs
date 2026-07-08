using System.Net.Http.Json;
using System.Text.Json.Serialization;

namespace Audixa.Desktop.Services;

public sealed class ExternalMetadataSearchService
{
    private static readonly Uri DefaultApiBaseUri = new("https://audixa-api.the7uya.workers.dev/");

    private readonly HttpClient _httpClient;
    private readonly Uri _apiBaseUri;

    public ExternalMetadataSearchService(
        HttpClient? httpClient = null,
        Uri? apiBaseUri = null)
    {
        _httpClient = httpClient ?? new HttpClient();
        _apiBaseUri = apiBaseUri ?? DefaultApiBaseUri;
    }

    public async Task<IReadOnlyList<DiscMetadataCandidate>> SearchAsync(
        string keyword,
        CdTableOfContents toc,
        IProgress<string>? progress = null,
        CancellationToken cancellationToken = default)
    {
        if (string.IsNullOrWhiteSpace(keyword))
        {
            AppLog.Info("External metadata search skipped", new Dictionary<string, object?>
            {
                ["reason"] = "empty_keyword"
            });
            return [];
        }

        AppLog.Info("External metadata search started", new Dictionary<string, object?>
        {
            ["keywordLength"] = keyword.Trim().Length,
            ["discId"] = toc.DiscId,
            ["trackCount"] = toc.TrackCount
        });
        progress?.Report("Audixa metadata APIを検索中");
        using var request = new HttpRequestMessage(HttpMethod.Post, new Uri(_apiBaseUri, "v1/metadata/search"))
        {
            Content = JsonContent.Create(new MetadataSearchRequest(
                keyword.Trim(),
                toc.TrackCount,
                Enumerable.Range(toc.FirstTrackNumber, toc.TrackCount)
                    .Select(toc.GetTrackDurationSeconds)
                    .ToArray()))
        };

        using var response = await _httpClient.SendAsync(request, cancellationToken);
        AppLog.Info("External metadata search response", new Dictionary<string, object?>
        {
            ["statusCode"] = (int)response.StatusCode
        });
        response.EnsureSuccessStatusCode();
        var result = await response.Content.ReadFromJsonAsync<MetadataSearchResponse>(cancellationToken: cancellationToken);
        progress?.Report("候補を整理中");

        var candidates = (result?.Candidates ?? [])
            .Select(candidate => ToDiscMetadataCandidate(candidate, toc))
            .OrderByDescending(candidate => candidate.Score)
            .ThenBy(candidate => candidate.Metadata.ReleaseTitle, StringComparer.CurrentCultureIgnoreCase)
            .ToList();
        AppLog.Info("External metadata search completed", new Dictionary<string, object?>
        {
            ["candidateCount"] = candidates.Count
        });
        return candidates;
    }

    private static DiscMetadataCandidate ToDiscMetadataCandidate(MetadataCandidateDto candidate, CdTableOfContents toc)
    {
        var tracks = candidate.Tracks
            .Select(track => new TrackMetadata(
                1,
                track.Index,
                string.IsNullOrWhiteSpace(track.Title) ? $"トラック {track.Index:00}" : track.Title,
                track.CreatorName ?? "",
                track.DurationSeconds))
            .OrderBy(track => track.TrackNumber)
            .ToList();

        var metadata = new DiscMetadata(
            candidate.Source,
            candidate.SourceId,
            candidate.Title,
            candidate.Title,
            string.IsNullOrWhiteSpace(candidate.CreatorName) ? "不明なクリエイター" : candidate.CreatorName,
            "CD",
            candidate.Tags.FirstOrDefault(tag => !string.Equals(tag, "music", StringComparison.OrdinalIgnoreCase)),
            candidate.ReleaseYear,
            null,
            1,
            1,
            tracks)
        {
            CoverImages = candidate.CoverImages
                .Where(image => !string.IsNullOrWhiteSpace(image.ImageUri))
                .Select(image => new CoverArtImage(
                    new Uri(image.ImageUri),
                    string.IsNullOrWhiteSpace(image.ThumbnailUri) ? null : new Uri(image.ThumbnailUri),
                    Thumbnail500Uri: null,
                    Thumbnail1200Uri: null,
                    image.IsFront,
                    image.Types))
                .ToList()
        };

        return new DiscMetadataCandidate(
            metadata,
            candidate.Score + (tracks.Count == toc.TrackCount ? 40 : 0),
            IsDefault: false,
            candidate.Reason);
    }

    private sealed record MetadataSearchRequest(
        [property: JsonPropertyName("keyword")] string Keyword,
        [property: JsonPropertyName("trackCount")] int TrackCount,
        [property: JsonPropertyName("trackDurationsSeconds")] IReadOnlyList<int> TrackDurationsSeconds);

    private sealed record MetadataSearchResponse(
        [property: JsonPropertyName("candidates")] IReadOnlyList<MetadataCandidateDto> Candidates);

    private sealed record MetadataCandidateDto(
        [property: JsonPropertyName("source")] string Source,
        [property: JsonPropertyName("sourceId")] string SourceId,
        [property: JsonPropertyName("title")] string Title,
        [property: JsonPropertyName("creatorName")] string CreatorName,
        [property: JsonPropertyName("kind")] string Kind,
        [property: JsonPropertyName("tags")] IReadOnlyList<string> Tags,
        [property: JsonPropertyName("releaseYear")] int? ReleaseYear,
        [property: JsonPropertyName("coverImages")] IReadOnlyList<MetadataCoverImageDto> CoverImages,
        [property: JsonPropertyName("tracks")] IReadOnlyList<MetadataTrackCandidateDto> Tracks,
        [property: JsonPropertyName("score")] int Score,
        [property: JsonPropertyName("reason")] string Reason);

    private sealed record MetadataCoverImageDto(
        [property: JsonPropertyName("imageUri")] string ImageUri,
        [property: JsonPropertyName("thumbnailUri")] string? ThumbnailUri,
        [property: JsonPropertyName("isFront")] bool IsFront,
        [property: JsonPropertyName("types")] IReadOnlyList<string> Types);

    private sealed record MetadataTrackCandidateDto(
        [property: JsonPropertyName("index")] int Index,
        [property: JsonPropertyName("title")] string Title,
        [property: JsonPropertyName("creatorName")] string? CreatorName,
        [property: JsonPropertyName("durationSeconds")] int? DurationSeconds);
}
