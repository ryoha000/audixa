using System.Text.Json;
using Audixa.Desktop.Services;

var tests = new (string Name, Action Body)[]
{
    ("MusicBrainz Disc ID matches the documented CD-DA example", DiscIdMatchesDocumentedExample),
    ("MusicBrainz TOC parameter uses sector offsets in API order", TocParameterUsesApiOrder),
    ("MusicBrainz lookup URIs escape query values", LookupUrisEscapeQueryValues),
    ("MusicBrainz parser maps release, medium, creator, genre, year, and tracks", ParserMapsMusicBrainzRelease),
    ("MusicBrainz parser returns null when no release matches the TOC", ParserReturnsNullWithoutMatchingRelease)
};

foreach (var test in tests)
{
    test.Body();
    Console.WriteLine($"PASS {test.Name}");
}

static void DiscIdMatchesDocumentedExample()
{
    var toc = new CdTableOfContents(
        1,
        6,
        95462,
        [150, 15363, 32314, 46592, 63414, 80489]);

    AssertEqual("49HHV7Eb8UKF3aQiNmu1GR8vKTY-", toc.DiscId);
}

static void TocParameterUsesApiOrder()
{
    var toc = new CdTableOfContents(
        1,
        3,
        45678,
        [150, 12345, 34567]);

    AssertEqual("1+3+45678+150+12345+34567", toc.ToMusicBrainzTocParameter());
}

static void LookupUrisEscapeQueryValues()
{
    var toc = new CdTableOfContents(
        1,
        3,
        45678,
        [150, 12345, 34567]);

    var discUri = MusicBrainzDiscMetadataService.BuildDiscIdLookupUri(
        new Uri("https://musicbrainz.org/ws/2/"),
        toc);
    var releaseUri = MusicBrainzDiscMetadataService.BuildReleaseLookupUri(
        new Uri("https://musicbrainz.org/ws/2/"),
        "release/with spaces",
        "recordings+artist-credits+media");

    AssertContains("toc=1%2B3%2B45678%2B150%2B12345%2B34567", discUri.AbsoluteUri);
    AssertContains("release/release%2Fwith%20spaces", releaseUri.AbsoluteUri);
    AssertContains("inc=recordings%2Bartist-credits%2Bmedia", releaseUri.AbsoluteUri);
}

static void ParserMapsMusicBrainzRelease()
{
    var discId = "49HHV7Eb8UKF3aQiNmu1GR8vKTY-";
    var toc = new CdTableOfContents(
        1,
        6,
        95462,
        [150, 15363, 32314, 46592, 63414, 80489]);

    using var document = JsonDocument.Parse($$"""
        {
          "releases": [
            {
              "id": "release-a",
              "title": "かけぬけ★青春スパーキング! COMPLETE SOUNDTRACK",
              "date": "2020-11-27",
              "status": "Official",
              "artist-credit": [
                { "name": "Various Artists", "joinphrase": "" }
              ],
              "label-info": [
                { "label": { "name": "SAGA PLANETS" } }
              ],
              "release-group": {
                "secondary-types": [ "Soundtrack" ]
              },
              "media": [
                {
                  "position": 1,
                  "format": "CD",
                  "track-count": 6,
                  "discs": [ { "id": "{{discId}}" } ],
                  "tracks": [
                    {
                      "position": 1,
                      "number": "1",
                      "title": "Love Vacation",
                      "length": 243000,
                      "artist-credit": [ { "name": "松下・nayuta", "joinphrase": "" } ]
                    },
                    {
                      "position": 2,
                      "number": "2",
                      "title": "夏・空・恋・心",
                      "length": 226000,
                      "artist-credit": [ { "name": "SAGA PLANETS", "joinphrase": "" } ]
                    },
                    {
                      "position": 3,
                      "number": "3",
                      "title": "青春☆始動!",
                      "length": 190000,
                      "artist-credit": [ { "name": "SAGA PLANETS", "joinphrase": "" } ]
                    },
                    {
                      "position": 4,
                      "number": "4",
                      "title": "quiet talk",
                      "length": 224000,
                      "artist-credit": [ { "name": "SAGA PLANETS", "joinphrase": "" } ]
                    },
                    {
                      "position": 5,
                      "number": "5",
                      "title": "ActiとNegatiの大騒乱",
                      "length": 227000,
                      "artist-credit": [ { "name": "SAGA PLANETS", "joinphrase": "" } ]
                    },
                    {
                      "position": 6,
                      "number": "6",
                      "title": "Antares",
                      "length": 199000,
                      "artist-credit": [ { "name": "SAGA PLANETS", "joinphrase": "" } ]
                    }
                  ]
                },
                {
                  "position": 2,
                  "format": "CD",
                  "track-count": 4,
                  "tracks": []
                }
              ]
            }
          ]
        }
        """);

    var metadata = MusicBrainzDiscMetadataParser.ParseBest(document.RootElement, toc);

    metadata = AssertNotNull(metadata);
    AssertEqual("MusicBrainz", metadata.Source);
    AssertEqual("release-a", metadata.SourceId);
    AssertEqual("かけぬけ★青春スパーキング! COMPLETE SOUNDTRACK", metadata.WorkTitle);
    AssertEqual("かけぬけ★青春スパーキング! COMPLETE SOUNDTRACK [Disc 1]", metadata.ReleaseTitle);
    AssertEqual("SAGA PLANETS", metadata.CreatorName);
    AssertEqual("Soundtrack", metadata.Genre);
    AssertEqual(2020, metadata.ReleaseYear);
    AssertEqual(1, metadata.DiscNumber);
    AssertEqual(2, metadata.DiscTotal);
    AssertEqual(6, metadata.Tracks.Count);
    AssertEqual("Love Vacation", metadata.Tracks[0].Title);
    AssertEqual("松下・nayuta", metadata.Tracks[0].CreatorName);
    AssertEqual("Antares", metadata.Tracks[5].Title);

    var directReleaseMetadata = MusicBrainzDiscMetadataParser.ParseBest(document.RootElement.GetProperty("releases")[0], toc);
    directReleaseMetadata = AssertNotNull(directReleaseMetadata);
    AssertEqual("かけぬけ★青春スパーキング! COMPLETE SOUNDTRACK [Disc 1]", directReleaseMetadata.ReleaseTitle);
}

static void ParserReturnsNullWithoutMatchingRelease()
{
    var toc = new CdTableOfContents(1, 2, 20000, [150, 10000]);
    using var document = JsonDocument.Parse("""{ "releases": [] }""");

    var metadata = MusicBrainzDiscMetadataParser.ParseBest(document.RootElement, toc);

    if (metadata is not null)
    {
        throw new InvalidOperationException("Expected parser to return null.");
    }
}

static T AssertNotNull<T>(T? value)
{
    if (value is null)
    {
        throw new InvalidOperationException("Expected a non-null value.");
    }

    return value;
}

static void AssertEqual<T>(T expected, T actual)
{
    if (!EqualityComparer<T>.Default.Equals(expected, actual))
    {
        throw new InvalidOperationException($"Expected {expected}, got {actual}.");
    }
}

static void AssertContains(string expected, string actual)
{
    if (!actual.Contains(expected, StringComparison.Ordinal))
    {
        throw new InvalidOperationException($"Expected '{actual}' to contain '{expected}'.");
    }
}
