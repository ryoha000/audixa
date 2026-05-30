using System.Globalization;
using System.Net;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;

namespace Audixa.Desktop.Services;

public sealed record CdTableOfContents(
    int FirstTrackNumber,
    int LastTrackNumber,
    int LeadOutSectorOffset,
    IReadOnlyList<int> TrackSectorOffsets)
{
    private const int CdFramesPerSecond = 75;

    public int TrackCount => LastTrackNumber - FirstTrackNumber + 1;

    public string DiscId => MusicBrainzDiscId.Calculate(this);

    public string ToMusicBrainzTocParameter()
    {
        var parts = new List<string>
        {
            FirstTrackNumber.ToString(CultureInfo.InvariantCulture),
            LastTrackNumber.ToString(CultureInfo.InvariantCulture),
            LeadOutSectorOffset.ToString(CultureInfo.InvariantCulture)
        };
        parts.AddRange(TrackSectorOffsets.Select(offset => offset.ToString(CultureInfo.InvariantCulture)));
        return string.Join('+', parts);
    }

    public int GetTrackDurationSeconds(int trackNumber)
    {
        var index = trackNumber - FirstTrackNumber;
        if (index < 0 || index >= TrackSectorOffsets.Count)
        {
            return 0;
        }

        var start = TrackSectorOffsets[index];
        var end = index + 1 < TrackSectorOffsets.Count ? TrackSectorOffsets[index + 1] : LeadOutSectorOffset;
        return Math.Max(0, end - start) / CdFramesPerSecond;
    }
}

public sealed record DiscMetadata(
    string Source,
    string SourceId,
    string WorkTitle,
    string ReleaseTitle,
    string CreatorName,
    string ReleaseKind,
    string? Genre,
    int? ReleaseYear,
    string? ReleaseGroupId,
    int DiscNumber,
    int DiscTotal,
    IReadOnlyList<TrackMetadata> Tracks);

public sealed record TrackMetadata(
    int DiscNumber,
    int TrackNumber,
    string Title,
    string CreatorName,
    int? DurationSeconds);

public static class MusicBrainzDiscId
{
    public static string Calculate(CdTableOfContents toc)
    {
        ArgumentOutOfRangeException.ThrowIfLessThan(toc.FirstTrackNumber, 1);
        ArgumentOutOfRangeException.ThrowIfGreaterThan(toc.LastTrackNumber, 99);

        if (toc.TrackSectorOffsets.Count != toc.TrackCount)
        {
            throw new ArgumentException("Track offset count must match the TOC track count.", nameof(toc));
        }

        var hashInput = new StringBuilder();
        hashInput.Append(toc.FirstTrackNumber.ToString("X2", CultureInfo.InvariantCulture));
        hashInput.Append(toc.LastTrackNumber.ToString("X2", CultureInfo.InvariantCulture));
        hashInput.Append(toc.LeadOutSectorOffset.ToString("X8", CultureInfo.InvariantCulture));

        for (var index = 0; index < 99; index++)
        {
            var offset = index < toc.TrackSectorOffsets.Count ? toc.TrackSectorOffsets[index] : 0;
            hashInput.Append(offset.ToString("X8", CultureInfo.InvariantCulture));
        }

        var digest = SHA1.HashData(Encoding.ASCII.GetBytes(hashInput.ToString()));
        return Convert.ToBase64String(digest)
            .Replace('+', '.')
            .Replace('/', '_')
            .Replace('=', '-');
    }
}

public sealed class MusicBrainzDiscMetadataService
{
    private static readonly Uri DefaultBaseUri = new("https://musicbrainz.org/ws/2/");

    private readonly HttpClient _httpClient;
    private readonly Uri _baseUri;

    public MusicBrainzDiscMetadataService(HttpClient? httpClient = null, Uri? baseUri = null)
    {
        _httpClient = httpClient ?? new HttpClient();
        _baseUri = baseUri ?? DefaultBaseUri;

        if (!_httpClient.DefaultRequestHeaders.UserAgent.Any())
        {
            _httpClient.DefaultRequestHeaders.UserAgent.ParseAdd("Audixa/0.1 (https://github.com/audixa/audixa)");
        }
    }

    public async Task<DiscMetadata?> LookupAsync(CdTableOfContents toc, CancellationToken cancellationToken = default)
    {
        var requestUri = BuildDiscIdLookupUri(_baseUri, toc);

        using var response = await _httpClient.GetAsync(requestUri, cancellationToken);
        if (response.StatusCode == HttpStatusCode.NotFound)
        {
            return null;
        }

        response.EnsureSuccessStatusCode();
        await using var stream = await response.Content.ReadAsStreamAsync(cancellationToken);
        using var document = await JsonDocument.ParseAsync(stream, cancellationToken: cancellationToken);

        if (!document.RootElement.TryGetProperty("releases", out var releases) ||
            releases.ValueKind != JsonValueKind.Array)
        {
            return null;
        }

        var releaseIds = releases.EnumerateArray()
            .Select(release => release.TryGetProperty("id", out var id) && id.ValueKind == JsonValueKind.String ? id.GetString() : null)
            .Where(id => !string.IsNullOrWhiteSpace(id))
            .Distinct(StringComparer.Ordinal)
            .ToList();

        var inc = "recordings+artist-credits+media+discids+release-groups+labels+genres+tags";
        for (var index = 0; index < releaseIds.Count; index++)
        {
            if (index > 0)
            {
                await Task.Delay(TimeSpan.FromSeconds(1.1), cancellationToken);
            }

            var releaseUri = BuildReleaseLookupUri(_baseUri, releaseIds[index]!, inc);
            using var releaseResponse = await _httpClient.GetAsync(releaseUri, cancellationToken);
            if (releaseResponse.StatusCode == HttpStatusCode.NotFound)
            {
                continue;
            }

            releaseResponse.EnsureSuccessStatusCode();
            await using var releaseStream = await releaseResponse.Content.ReadAsStreamAsync(cancellationToken);
            using var releaseDocument = await JsonDocument.ParseAsync(releaseStream, cancellationToken: cancellationToken);
            var metadata = MusicBrainzDiscMetadataParser.ParseBest(releaseDocument.RootElement, toc);
            if (metadata is not null)
            {
                return metadata;
            }
        }

        return null;
    }

    public static Uri BuildDiscIdLookupUri(Uri baseUri, CdTableOfContents toc)
    {
        return new Uri(
            baseUri,
            $"discid/{Uri.EscapeDataString(toc.DiscId)}?toc={Uri.EscapeDataString(toc.ToMusicBrainzTocParameter())}&cdstubs=no&fmt=json");
    }

    public static Uri BuildReleaseLookupUri(Uri baseUri, string releaseId, string inc)
    {
        return new Uri(
            baseUri,
            $"release/{Uri.EscapeDataString(releaseId)}?inc={Uri.EscapeDataString(inc)}&fmt=json");
    }
}

public static class MusicBrainzDiscMetadataParser
{
    public static DiscMetadata? ParseBest(JsonElement root, CdTableOfContents toc)
    {
        if (TryGetArray(root, "releases", out var releases))
        {
            return ParseBestReleaseCandidates(releases.EnumerateArray(), toc);
        }

        if (TryGetArray(root, "media", out _))
        {
            return ParseBestReleaseCandidates([root], toc);
        }

        return null;
    }

    public static DiscMetadata? ParseBestReleaseCandidates(IEnumerable<JsonElement> releases, CdTableOfContents toc)
    {
        ParsedCandidate? best = null;
        foreach (var release in releases)
        {
            if (!TryGetArray(release, "media", out var media))
            {
                continue;
            }

            foreach (var medium in media.EnumerateArray())
            {
                var candidate = ParseCandidate(release, medium, toc);
                if (candidate is not null && (best is null || candidate.Score > best.Score))
                {
                    best = candidate;
                }
            }
        }

        return best?.Metadata;
    }

    private static ParsedCandidate? ParseCandidate(JsonElement release, JsonElement medium, CdTableOfContents toc)
    {
        var tracks = ParseTracks(medium, toc);
        if (tracks.Count == 0)
        {
            return null;
        }

        var score = ScoreCandidate(release, medium, tracks, toc);
        if (score <= 0)
        {
            return null;
        }

        var workTitle = GetString(release, "title") ?? "Untitled work";
        var discNumber = GetInt32(medium, "position") ?? 1;
        var discTotal = GetArrayLength(release, "media") ?? 1;
        var releaseTitle = discTotal > 1 ? $"{workTitle} [Disc {discNumber}]" : workTitle;
        var creatorName = NormalizeCreatorName(GetArtistCreditPhrase(release), GetFirstLabelName(release));
        var releaseYear = ParseYear(GetString(release, "date")) ?? ParseReleaseEventYear(release);
        var genre = GetReleaseGenre(release);
        var releaseGroupId = TryGetObject(release, "release-group", out var releaseGroup)
            ? GetString(releaseGroup, "id")
            : null;

        return new ParsedCandidate(
            score,
            new DiscMetadata(
                "MusicBrainz",
                GetString(release, "id") ?? string.Empty,
                workTitle,
                releaseTitle,
                creatorName,
                "CD",
                genre,
                releaseYear,
                releaseGroupId,
                discNumber,
                discTotal,
                tracks));
    }

    private static int ScoreCandidate(JsonElement release, JsonElement medium, IReadOnlyList<TrackMetadata> tracks, CdTableOfContents toc)
    {
        var score = 0;
        if (MediumHasDiscId(medium, toc.DiscId))
        {
            score += 1000;
        }

        if ((GetInt32(medium, "track-count") ?? tracks.Count) == toc.TrackCount)
        {
            score += 500;
        }

        if (string.Equals(GetString(medium, "format"), "CD", StringComparison.OrdinalIgnoreCase))
        {
            score += 50;
        }

        var status = GetString(release, "status");
        if (string.Equals(status, "Official", StringComparison.OrdinalIgnoreCase) ||
            string.Equals(status, "Promotion", StringComparison.OrdinalIgnoreCase))
        {
            score += 20;
        }

        foreach (var track in tracks)
        {
            if (track.DurationSeconds is null)
            {
                continue;
            }

            score -= Math.Min(40, Math.Abs(track.DurationSeconds.Value - toc.GetTrackDurationSeconds(track.TrackNumber)));
        }

        return score;
    }

    private static List<TrackMetadata> ParseTracks(JsonElement medium, CdTableOfContents toc)
    {
        if (!TryGetArray(medium, "tracks", out var tracksElement))
        {
            return [];
        }

        var discNumber = GetInt32(medium, "position") ?? 1;
        var tracks = new List<TrackMetadata>();
        foreach (var track in tracksElement.EnumerateArray())
        {
            var position = GetInt32(track, "position") ?? GetInt32(track, "number");
            if (position is null)
            {
                continue;
            }

            var title = GetString(track, "title") ?? GetNestedString(track, "recording", "title") ?? $"Track {position.Value:00}";
            var creatorName = GetArtistCreditPhrase(track);
            if (string.IsNullOrWhiteSpace(creatorName) && TryGetObject(track, "recording", out var recording))
            {
                creatorName = GetArtistCreditPhrase(recording);
            }

            var lengthMs = GetInt32(track, "length") ?? GetNestedInt32(track, "recording", "length");
            tracks.Add(new TrackMetadata(
                discNumber,
                position.Value,
                title,
                string.IsNullOrWhiteSpace(creatorName) ? string.Empty : creatorName,
                lengthMs is null ? null : Math.Max(0, (int)Math.Round(lengthMs.Value / 1000.0))));
        }

        return tracks.Count == toc.TrackCount ? tracks : [];
    }

    private static bool MediumHasDiscId(JsonElement medium, string discId)
    {
        if (!TryGetArray(medium, "discs", out var discs))
        {
            return false;
        }

        return discs.EnumerateArray()
            .Select(disc => GetString(disc, "id"))
            .Any(id => string.Equals(id, discId, StringComparison.Ordinal));
    }

    private static string NormalizeCreatorName(string? artistCredit, string? labelName)
    {
        if (string.Equals(artistCredit, "Various Artists", StringComparison.OrdinalIgnoreCase) &&
            !string.IsNullOrWhiteSpace(labelName))
        {
            return labelName;
        }

        return string.IsNullOrWhiteSpace(artistCredit) ? labelName ?? "Unknown creator" : artistCredit;
    }

    private static string? GetReleaseGenre(JsonElement release)
    {
        if (TryGetObject(release, "release-group", out var releaseGroup) &&
            TryGetArray(releaseGroup, "secondary-types", out var secondaryTypes))
        {
            foreach (var secondaryType in secondaryTypes.EnumerateArray())
            {
                if (secondaryType.ValueKind == JsonValueKind.String &&
                    string.Equals(secondaryType.GetString(), "Soundtrack", StringComparison.OrdinalIgnoreCase))
                {
                    return "Soundtrack";
                }
            }
        }

        if (TryGetArray(release, "genres", out var genres))
        {
            var genre = genres.EnumerateArray()
                .Select(item => GetString(item, "name"))
                .FirstOrDefault(value => !string.IsNullOrWhiteSpace(value));
            if (!string.IsNullOrWhiteSpace(genre))
            {
                return genre;
            }
        }

        if (TryGetArray(release, "tags", out var tags))
        {
            return tags.EnumerateArray()
                .Select(item => GetString(item, "name"))
                .FirstOrDefault(value => !string.IsNullOrWhiteSpace(value));
        }

        return null;
    }

    private static int? ParseReleaseEventYear(JsonElement release)
    {
        if (!TryGetArray(release, "release-events", out var events))
        {
            return null;
        }

        return events.EnumerateArray()
            .Select(item => ParseYear(GetString(item, "date")))
            .FirstOrDefault(year => year is not null);
    }

    private static int? ParseYear(string? date)
    {
        if (string.IsNullOrWhiteSpace(date) || date.Length < 4)
        {
            return null;
        }

        return int.TryParse(date[..4], NumberStyles.None, CultureInfo.InvariantCulture, out var year) ? year : null;
    }

    private static string? GetFirstLabelName(JsonElement release)
    {
        if (!TryGetArray(release, "label-info", out var labelInfo))
        {
            return null;
        }

        foreach (var item in labelInfo.EnumerateArray())
        {
            if (TryGetObject(item, "label", out var label))
            {
                var name = GetString(label, "name");
                if (!string.IsNullOrWhiteSpace(name))
                {
                    return name;
                }
            }
        }

        return null;
    }

    private static string? GetArtistCreditPhrase(JsonElement element)
    {
        if (!TryGetArray(element, "artist-credit", out var artistCredits))
        {
            return null;
        }

        var builder = new StringBuilder();
        foreach (var credit in artistCredits.EnumerateArray())
        {
            builder.Append(GetString(credit, "name"));
            builder.Append(GetString(credit, "joinphrase"));
        }

        return builder.Length == 0 ? null : builder.ToString();
    }

    private static int? GetArrayLength(JsonElement element, string propertyName)
    {
        return TryGetArray(element, propertyName, out var array) ? array.GetArrayLength() : null;
    }

    private static string? GetNestedString(JsonElement element, string objectName, string propertyName)
    {
        return TryGetObject(element, objectName, out var nested) ? GetString(nested, propertyName) : null;
    }

    private static int? GetNestedInt32(JsonElement element, string objectName, string propertyName)
    {
        return TryGetObject(element, objectName, out var nested) ? GetInt32(nested, propertyName) : null;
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
            JsonValueKind.String when int.TryParse(value.GetString(), NumberStyles.None, CultureInfo.InvariantCulture, out var number) => number,
            _ => null
        };
    }

    private static bool TryGetArray(JsonElement element, string propertyName, out JsonElement value)
    {
        return element.TryGetProperty(propertyName, out value) && value.ValueKind == JsonValueKind.Array;
    }

    private static bool TryGetObject(JsonElement element, string propertyName, out JsonElement value)
    {
        return element.TryGetProperty(propertyName, out value) && value.ValueKind == JsonValueKind.Object;
    }

    private sealed record ParsedCandidate(int Score, DiscMetadata Metadata);
}
