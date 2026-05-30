using System.Net;
using System.Text.Json;
using Audixa.Desktop.Services;

var tests = new (string Name, Func<Task> Body)[]
{
    ("MusicBrainz Disc ID matches the documented CD-DA example", () => RunSync(DiscIdMatchesDocumentedExample)),
    ("MusicBrainz TOC parameter uses sector offsets in API order", () => RunSync(TocParameterUsesApiOrder)),
    ("MusicBrainz lookup URIs escape query values", () => RunSync(LookupUrisEscapeQueryValues)),
    ("MusicBrainz parser maps release, medium, creator, genre, year, and tracks", () => RunSync(ParserMapsMusicBrainzRelease)),
    ("MusicBrainz parser returns null when no release matches the TOC", () => RunSync(ParserReturnsNullWithoutMatchingRelease)),
    ("Cover Art Archive parser prefers front 500px thumbnails", () => RunSync(CoverArtParserPrefersFrontThumbnail)),
    ("Cover Art Archive service downloads preferred cover bytes", CoverArtServiceDownloadsPreferredCoverBytes)
};

foreach (var test in tests)
{
    await test.Body();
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
                "id": "release-group-a",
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
    AssertEqual("release-group-a", metadata.ReleaseGroupId);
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

static void CoverArtParserPrefersFrontThumbnail()
{
    using var document = JsonDocument.Parse("""
        {
          "images": [
            {
              "id": 1,
              "front": false,
              "back": true,
              "types": [ "Back" ],
              "image": "http://coverartarchive.org/release/a/1.jpg",
              "thumbnails": {
                "500": "http://coverartarchive.org/release/a/1-500.jpg"
              }
            },
            {
              "id": 2,
              "front": true,
              "back": false,
              "types": [ "Front" ],
              "image": "http://coverartarchive.org/release/a/2.jpg",
              "thumbnails": {
                "250": "http://coverartarchive.org/release/a/2-250.jpg",
                "500": "http://coverartarchive.org/release/a/2-500.jpg",
                "1200": "http://coverartarchive.org/release/a/2-1200.jpg"
              }
            }
          ]
        }
        """);

    var image = CoverArtArchiveParser.ParsePreferred(document.RootElement);

    image = AssertNotNull(image);
    AssertEqual(new Uri("https://coverartarchive.org/release/a/2.jpg"), image.ImageUri);
    AssertEqual(new Uri("https://coverartarchive.org/release/a/2-500.jpg"), image.PreferredDisplayUri);
    AssertEqual(true, image.IsFront);
}

static async Task CoverArtServiceDownloadsPreferredCoverBytes()
{
    var handler = new FakeHttpMessageHandler(request =>
    {
        if (request.RequestUri?.AbsolutePath == "/release/release-a")
        {
            return new HttpResponseMessage(HttpStatusCode.OK)
            {
                Content = new StringContent("""
                    {
                      "images": [
                        {
                          "front": true,
                          "types": [ "Front" ],
                          "image": "https://cdn.example.test/original.jpg",
                          "thumbnails": {
                            "500": "https://cdn.example.test/cover-500.jpg"
                          }
                        }
                      ]
                    }
                    """)
            };
        }

        if (request.RequestUri?.AbsoluteUri == "https://cdn.example.test/cover-500.jpg")
        {
            return new HttpResponseMessage(HttpStatusCode.OK)
            {
                Content = new ByteArrayContent([0xFF, 0xD8, 0xFF, 0xD9])
            };
        }

        return new HttpResponseMessage(HttpStatusCode.NotFound);
    });

    using var httpClient = new HttpClient(handler);
    var service = new CoverArtArchiveService(httpClient, new Uri("https://coverartarchive.org/"));
    var image = await service.LookupAsync("release-a");
    image = AssertNotNull(image);

    var tempDirectory = Path.Combine(Path.GetTempPath(), "audixa-cover-test-" + Guid.NewGuid().ToString("n"));
    try
    {
        var path = await service.DownloadPreferredAsync(image, tempDirectory);
        AssertEqual(Path.Combine(tempDirectory, "cover.jpg"), path);
        AssertEqual(4L, new FileInfo(path).Length);
    }
    finally
    {
        Directory.Delete(tempDirectory, recursive: true);
    }
}

static Task RunSync(Action action)
{
    action();
    return Task.CompletedTask;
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

sealed class FakeHttpMessageHandler(Func<HttpRequestMessage, HttpResponseMessage> handler) : HttpMessageHandler
{
    protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
    {
        return Task.FromResult(handler(request));
    }
}
