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
    IReadOnlyList<TrackMetadata> Tracks)
{
    public IReadOnlyList<CoverArtImage> CoverImages { get; init; } = [];
}

public sealed record DiscMetadataCandidate(
    DiscMetadata Metadata,
    int Score,
    bool IsDefault,
    string Reason)
{
    public override string ToString()
    {
        var marker = IsDefault ? "推奨: " : string.Empty;
        return $"{marker}{Metadata.ReleaseTitle} / {Metadata.CreatorName} ({Metadata.Source})";
    }
}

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
    private const string DiscIdLookupIncludes = "artist-credits+labels+recordings+release-groups";
    private const string ReleaseLookupIncludes = "recordings+artist-credits+media+discids+release-groups+labels+genres+tags";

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
        var candidates = await LookupCandidatesAsync(toc, cancellationToken);
        return candidates.FirstOrDefault(candidate => candidate.IsDefault)?.Metadata;
    }

    public async Task<IReadOnlyList<DiscMetadataCandidate>> LookupCandidatesAsync(
        CdTableOfContents toc,
        CancellationToken cancellationToken = default)
    {
        var requestUri = BuildDiscIdLookupUri(_baseUri, toc);
        AppLog.Info("MusicBrainz Disc ID lookup started", new Dictionary<string, object?>
        {
            ["discId"] = toc.DiscId,
            ["trackCount"] = toc.TrackCount,
            ["requestPath"] = requestUri.AbsolutePath
        });

        using var response = await _httpClient.GetAsync(requestUri, cancellationToken);
        if (response.StatusCode == HttpStatusCode.NotFound)
        {
            AppLog.Info("MusicBrainz Disc ID lookup completed", new Dictionary<string, object?>
            {
                ["discId"] = toc.DiscId,
                ["statusCode"] = (int)response.StatusCode,
                ["candidateCount"] = 0
            });
            return [];
        }

        AppLog.Info("MusicBrainz Disc ID lookup response", new Dictionary<string, object?>
        {
            ["discId"] = toc.DiscId,
            ["statusCode"] = (int)response.StatusCode
        });
        response.EnsureSuccessStatusCode();
        await using var stream = await response.Content.ReadAsStreamAsync(cancellationToken);
        using var document = await JsonDocument.ParseAsync(stream, cancellationToken: cancellationToken);

        if (!document.RootElement.TryGetProperty("releases", out var releases) ||
            releases.ValueKind != JsonValueKind.Array)
        {
            return [];
        }

        var parsedCandidates = MusicBrainzDiscMetadataParser.ParseCandidates(document.RootElement, toc);
        if (parsedCandidates.Count > 0)
        {
            var marked = MarkDefaultCandidates(parsedCandidates, allowDefault: true);
            AppLog.Info("MusicBrainz Disc ID lookup completed", new Dictionary<string, object?>
            {
                ["discId"] = toc.DiscId,
                ["candidateCount"] = marked.Count,
                ["hasDefault"] = marked.Any(candidate => candidate.IsDefault)
            });
            return marked;
        }

        var summaryCandidates = MusicBrainzDiscMetadataParser.ParseSummaryCandidates(releases);
        var summary = MarkDefaultCandidates(summaryCandidates, allowDefault: false);
        AppLog.Info("MusicBrainz Disc ID lookup completed", new Dictionary<string, object?>
        {
            ["discId"] = toc.DiscId,
            ["candidateCount"] = summary.Count,
            ["summaryOnly"] = true
        });
        return summary;
    }

    public async Task<DiscMetadata?> LookupReleaseAsync(
        string releaseId,
        CdTableOfContents toc,
        CancellationToken cancellationToken = default)
    {
        if (string.IsNullOrWhiteSpace(releaseId))
        {
            return null;
        }

        var releaseUri = BuildReleaseLookupUri(_baseUri, releaseId, ReleaseLookupIncludes);
        AppLog.Info("MusicBrainz release lookup started", new Dictionary<string, object?>
        {
            ["releaseId"] = releaseId,
            ["discId"] = toc.DiscId,
            ["requestPath"] = releaseUri.AbsolutePath
        });
        using var releaseResponse = await _httpClient.GetAsync(releaseUri, cancellationToken);
        if (releaseResponse.StatusCode == HttpStatusCode.NotFound)
        {
            AppLog.Info("MusicBrainz release lookup completed", new Dictionary<string, object?>
            {
                ["releaseId"] = releaseId,
                ["statusCode"] = (int)releaseResponse.StatusCode,
                ["found"] = false
            });
            return null;
        }

        AppLog.Info("MusicBrainz release lookup response", new Dictionary<string, object?>
        {
            ["releaseId"] = releaseId,
            ["statusCode"] = (int)releaseResponse.StatusCode
        });
        releaseResponse.EnsureSuccessStatusCode();
        await using var releaseStream = await releaseResponse.Content.ReadAsStreamAsync(cancellationToken);
        using var releaseDocument = await JsonDocument.ParseAsync(releaseStream, cancellationToken: cancellationToken);
        var metadata = MusicBrainzDiscMetadataParser.ParseBest(releaseDocument.RootElement, toc);
        AppLog.Info("MusicBrainz release lookup completed", new Dictionary<string, object?>
        {
            ["releaseId"] = releaseId,
            ["found"] = metadata is not null,
            ["trackCount"] = metadata?.Tracks.Count
        });
        return metadata;
    }

    public static Uri BuildDiscIdLookupUri(Uri baseUri, CdTableOfContents toc)
    {
        return new Uri(
            baseUri,
            $"discid/{Uri.EscapeDataString(toc.DiscId)}?toc={Uri.EscapeDataString(toc.ToMusicBrainzTocParameter())}&inc={Uri.EscapeDataString(DiscIdLookupIncludes)}&cdstubs=no&fmt=json");
    }

    public static Uri BuildReleaseLookupUri(Uri baseUri, string releaseId, string inc)
    {
        return new Uri(
            baseUri,
            $"release/{Uri.EscapeDataString(releaseId)}?inc={Uri.EscapeDataString(inc)}&fmt=json");
    }

    private static IReadOnlyList<DiscMetadataCandidate> MarkDefaultCandidates(
        IReadOnlyList<DiscMetadataCandidate> candidates,
        bool allowDefault)
    {
        if (candidates.Count == 0)
        {
            return [];
        }

        var ordered = candidates
            .OrderByDescending(candidate => candidate.Score)
            .ThenBy(candidate => candidate.Metadata.ReleaseTitle, StringComparer.CurrentCultureIgnoreCase)
            .ToList();
        if (!allowDefault)
        {
            return ordered
                .Select(candidate => candidate with
                {
                    IsDefault = false,
                    Reason = "初回Disc ID lookupにトラック詳細がないため未採点です"
                })
                .ToList();
        }

        var best = ordered[0];
        return ordered
            .Select(candidate => candidate with
            {
                IsDefault = ReferenceEquals(candidate, best),
                Reason = ReferenceEquals(candidate, best) ? "Disc ID、トラック数、再生時間から最も近い候補です" : candidate.Reason
            })
            .ToList();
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
        return ParseCandidateEntries(releases, toc)
            .OrderByDescending(candidate => candidate.Score)
            .FirstOrDefault()
            ?.Metadata;
    }

    public static IReadOnlyList<DiscMetadataCandidate> ParseCandidates(JsonElement root, CdTableOfContents toc)
    {
        if (TryGetArray(root, "releases", out var releases))
        {
            return ParseCandidateEntries(releases.EnumerateArray(), toc)
                .Select(candidate => ToDiscMetadataCandidate(candidate, isDefault: false))
                .ToList();
        }

        if (TryGetArray(root, "media", out _))
        {
            return ParseCandidateEntries([root], toc)
                .Select(candidate => ToDiscMetadataCandidate(candidate, isDefault: false))
                .ToList();
        }

        return [];
    }

    public static IReadOnlyList<DiscMetadataCandidate> ParseSummaryCandidates(JsonElement releases)
    {
        if (releases.ValueKind != JsonValueKind.Array)
        {
            return [];
        }

        return releases.EnumerateArray()
            .Select(ParseSummaryCandidate)
            .Where(candidate => candidate is not null)
            .Select(candidate => candidate!)
            .ToList();
    }

    private static DiscMetadataCandidate? ParseSummaryCandidate(JsonElement release)
    {
        var title = GetString(release, "title");
        if (string.IsNullOrWhiteSpace(title))
        {
            return null;
        }

        var creatorName = NormalizeCreatorName(GetArtistCreditPhrase(release), GetFirstLabelName(release));
        var releaseYear = ParseYear(GetString(release, "date")) ?? ParseReleaseEventYear(release);
        var releaseGroupId = TryGetObject(release, "release-group", out var releaseGroup)
            ? GetString(releaseGroup, "id")
            : null;
        var discTotal = GetArrayLength(release, "media") ?? 1;

        return new DiscMetadataCandidate(
            new DiscMetadata(
                "MusicBrainz",
                GetString(release, "id") ?? string.Empty,
                title,
                title,
                creatorName,
                "CD",
                GetReleaseGenre(release),
                releaseYear,
                releaseGroupId,
                1,
                discTotal,
                []),
            0,
            false,
            "MusicBrainzのDisc ID候補");
    }

    private static IEnumerable<ParsedCandidate> ParseCandidateEntries(IEnumerable<JsonElement> releases, CdTableOfContents toc)
    {
        foreach (var release in releases)
        {
            if (!TryGetArray(release, "media", out var media))
            {
                continue;
            }

            foreach (var medium in media.EnumerateArray())
            {
                var candidate = ParseCandidate(release, medium, toc);
                if (candidate is not null)
                {
                    yield return candidate;
                }
            }
        }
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

        score += ScoreTrackDurations(tracks, toc);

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

        return score;
    }

    private static int ScoreTrackDurations(IReadOnlyList<TrackMetadata> tracks, CdTableOfContents toc)
    {
        var tracksWithDuration = tracks.Where(track => track.DurationSeconds is not null).ToList();
        if (tracksWithDuration.Count == 0)
        {
            return 0;
        }

        var score = tracksWithDuration.Count == toc.TrackCount ? 200 : 0;
        foreach (var track in tracksWithDuration)
        {
            var difference = Math.Abs(track.DurationSeconds!.Value - toc.GetTrackDurationSeconds(track.TrackNumber));
            score += difference switch
            {
                <= 2 => 25,
                <= 5 => 18,
                <= 10 => 8,
                _ => -Math.Min(60, difference)
            };
        }

        return score;
    }

    private static DiscMetadataCandidate ToDiscMetadataCandidate(ParsedCandidate candidate, bool isDefault)
    {
        return new DiscMetadataCandidate(
            candidate.Metadata,
            candidate.Score,
            isDefault,
            HasCompleteTrackDurations(candidate.Metadata) ?
                "Disc ID、トラック数、再生時間で照合しました" :
                "Disc IDとトラック数で照合しました");
    }

    private static bool HasCompleteTrackDurations(DiscMetadata metadata)
    {
        return metadata.Tracks.Count > 0 && metadata.Tracks.All(track => track.DurationSeconds is not null);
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
