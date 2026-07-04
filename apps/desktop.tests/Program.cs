using System.Net;
using System.Text.Json;
using Audixa.Desktop.Services;

var tests = new (string Name, Func<Task> Body)[]
{
    ("MusicBrainz Disc ID matches the documented CD-DA example", () => RunSync(DiscIdMatchesDocumentedExample)),
    ("MusicBrainz TOC parameter uses sector offsets in API order", () => RunSync(TocParameterUsesApiOrder)),
    ("MusicBrainz lookup URIs escape query values", () => RunSync(LookupUrisEscapeQueryValues)),
    ("MusicBrainz service returns ambiguous candidates without a default", MusicBrainzServiceReturnsAmbiguousCandidatesWithoutDefault),
    ("MusicBrainz service scores enriched Disc ID lookup candidates", MusicBrainzServiceScoresEnrichedDiscIdLookupCandidates),
    ("MusicBrainz parser maps release, medium, creator, genre, year, and tracks", () => RunSync(ParserMapsMusicBrainzRelease)),
    ("MusicBrainz parser returns null when no release matches the TOC", () => RunSync(ParserReturnsNullWithoutMatchingRelease)),
    ("External metadata search maps Bangumi music subjects", ExternalMetadataSearchMapsBangumiMusicSubjects),
    ("External metadata search maps VGMdb album results", ExternalMetadataSearchMapsVgmdbAlbumResults),
    ("Cover Art Archive parser prefers front 500px thumbnails", () => RunSync(CoverArtParserPrefersFrontThumbnail)),
    ("Cover Art Archive service returns release and release group candidates", CoverArtServiceReturnsCoverCandidates),
    ("Cover Art Archive service downloads preferred cover bytes", CoverArtServiceDownloadsPreferredCoverBytes),
    ("Local file import keeps source titles and folder indexed import labels", () => RunSync(LocalFileImportKeepsSourceTitlesAndFolderIndexedImportLabels)),
    ("Local file import uses source folder for root files", () => RunSync(LocalFileImportUsesSourceFolderForRootFiles))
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
    AssertContains("inc=artist-credits%2Blabels%2Brecordings%2Brelease-groups", discUri.AbsoluteUri);
    AssertContains("release/release%2Fwith%20spaces", releaseUri.AbsoluteUri);
    AssertContains("inc=recordings%2Bartist-credits%2Bmedia", releaseUri.AbsoluteUri);
}

static async Task MusicBrainzServiceReturnsAmbiguousCandidatesWithoutDefault()
{
    var toc = new CdTableOfContents(1, 2, 25239, [150, 12685]);
    var handler = new FakeHttpMessageHandler(request =>
    {
        if (request.RequestUri?.AbsolutePath.EndsWith($"/discid/{toc.DiscId}", StringComparison.Ordinal) == true)
        {
            return new HttpResponseMessage(HttpStatusCode.OK)
            {
                Content = new StringContent("""
                    {
                      "releases": [
                        { "id": "release-a", "title": "The One" },
                        { "id": "release-b", "title": "TVアニメ「ハミダシクリエイティブ」主題歌CD" }
                      ]
                    }
                    """)
            };
        }

        throw new InvalidOperationException("Ambiguous Disc ID lookups must not fetch release details before the user picks a candidate.");
    });

    using var httpClient = new HttpClient(handler);
    var service = new MusicBrainzDiscMetadataService(httpClient, new Uri("https://musicbrainz.example.test/ws/2/"));

    var candidates = await service.LookupCandidatesAsync(toc);
    var metadata = await service.LookupAsync(toc);

    if (metadata is not null)
    {
        throw new InvalidOperationException("Expected ambiguous Disc ID lookup to return null.");
    }

    AssertEqual(2, candidates.Count);
    AssertEqual(false, candidates.Any(candidate => candidate.IsDefault));
    AssertEqual(true, candidates.Any(candidate => candidate.Metadata.ReleaseTitle == "The One"));
    AssertEqual(true, candidates.Any(candidate => candidate.Metadata.ReleaseTitle == "TVアニメ「ハミダシクリエイティブ」主題歌CD"));
}

static async Task MusicBrainzServiceScoresEnrichedDiscIdLookupCandidates()
{
    var toc = new CdTableOfContents(1, 2, 30150, [150, 15150]);
    var handler = new FakeHttpMessageHandler(request =>
    {
        if (request.RequestUri?.AbsolutePath.EndsWith($"/discid/{toc.DiscId}", StringComparison.Ordinal) == true)
        {
            return new HttpResponseMessage(HttpStatusCode.OK)
            {
                Content = new StringContent($$"""
                    {
                      "releases": [
                        {
                          "id": "release-exact",
                          "title": "Exact Drama CD",
                          "date": "2025-04-01",
                          "status": "Official",
                          "artist-credit": [ { "name": "Exact Circle", "joinphrase": "" } ],
                          "release-group": { "id": "group-exact", "secondary-types": [ "Soundtrack" ] },
                          "media": [
                            {
                              "position": 1,
                              "format": "CD",
                              "track-count": 2,
                              "discs": [ { "id": "{{toc.DiscId}}" } ],
                              "tracks": [
                                { "position": 1, "number": "1", "title": "Opening", "length": 200000 },
                                { "position": 2, "number": "2", "title": "Talk", "length": 200000 }
                              ]
                            }
                          ]
                        },
                        {
                          "id": "release-loose",
                          "title": "Loose Drama CD",
                          "date": "2025-04-01",
                          "status": "Official",
                          "artist-credit": [ { "name": "Loose Circle", "joinphrase": "" } ],
                          "media": [
                            {
                              "position": 1,
                              "format": "CD",
                              "track-count": 2,
                              "discs": [ { "id": "{{toc.DiscId}}" } ],
                              "tracks": [
                                { "position": 1, "number": "1", "title": "Opening", "length": 260000 },
                                { "position": 2, "number": "2", "title": "Talk", "length": 260000 }
                              ]
                            }
                          ]
                        }
                      ]
                    }
                    """)
            };
        }

        throw new InvalidOperationException("Enriched Disc ID lookups must not fetch release details before the user picks a candidate.");
    });

    using var httpClient = new HttpClient(handler);
    var service = new MusicBrainzDiscMetadataService(httpClient, new Uri("https://musicbrainz.example.test/ws/2/"));

    var candidates = await service.LookupCandidatesAsync(toc);

    AssertEqual(2, candidates.Count);
    AssertEqual("Exact Drama CD", candidates[0].Metadata.WorkTitle);
    AssertEqual(true, candidates[0].IsDefault);
    AssertEqual(false, candidates.Skip(1).Any(candidate => candidate.IsDefault));
    AssertEqual(2, candidates[0].Metadata.Tracks.Count);
    AssertEqual(true, candidates[0].Score > candidates[1].Score);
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

static async Task ExternalMetadataSearchMapsBangumiMusicSubjects()
{
    var toc = new CdTableOfContents(1, 2, 25239, [150, 12685]);
    var handler = new FakeHttpMessageHandler(request =>
    {
        if (request.RequestUri?.AbsolutePath == "/v1/devices/register")
        {
            return new HttpResponseMessage(HttpStatusCode.OK)
            {
                Content = new StringContent("""{ "deviceId": "device_desktop_test", "deviceToken": "test-token", "expiresAt": "2026-01-01T00:00:00Z" }""")
            };
        }

        if (request.RequestUri?.AbsolutePath == "/v1/metadata/search")
        {
            AssertEqual("Bearer test-token", request.Headers.Authorization?.ToString());
            return new HttpResponseMessage(HttpStatusCode.OK)
            {
                Content = new StringContent("""
                    {
                      "candidates": [
                        {
                          "source": "Bangumi",
                          "sourceId": "570100",
                          "title": "アニメ『ハミダシクリエイティブ』Blu-ray 初回限定版 特典主題歌CD",
                          "creatorName": "櫻川めぐ",
                          "kind": "music",
                          "tags": ["music", "anime"],
                          "releaseYear": 2025,
                          "coverImages": [
                            {
                              "imageUri": "https://img.example.test/bangumi-large.jpg",
                              "thumbnailUri": "https://img.example.test/bangumi-common.jpg",
                              "isFront": true,
                              "types": ["Front"]
                            }
                          ],
                          "tracks": [
                            { "index": 1, "title": "はよ、New World.", "creatorName": null, "durationSeconds": null },
                            { "index": 2, "title": "はよ、New World. (Instrumental)", "creatorName": null, "durationSeconds": null }
                          ],
                          "score": 540,
                          "reason": "Bangumi search candidate"
                        }
                      ]
                    }
                    """)
            };
        }

        throw new InvalidOperationException($"Unexpected lookup {request.RequestUri}.");
    });

    using var httpClient = new HttpClient(handler);
    var service = new ExternalMetadataSearchService(httpClient, new Uri("https://audixa-api.example.test/"));

    var candidates = await service.SearchAsync("はよ、New World.", toc);

    AssertEqual(1, candidates.Count);
    AssertEqual("Bangumi", candidates[0].Metadata.Source);
    AssertEqual("570100", candidates[0].Metadata.SourceId);
    AssertEqual("アニメ『ハミダシクリエイティブ』Blu-ray 初回限定版 特典主題歌CD", candidates[0].Metadata.ReleaseTitle);
    AssertEqual("櫻川めぐ", candidates[0].Metadata.CreatorName);
    AssertEqual(2, candidates[0].Metadata.Tracks.Count);
    AssertEqual("はよ、New World. (Instrumental)", candidates[0].Metadata.Tracks[1].Title);
    AssertEqual(1, candidates[0].Metadata.CoverImages.Count);
    AssertEqual(new Uri("https://img.example.test/bangumi-large.jpg"), candidates[0].Metadata.CoverImages[0].ImageUri);
    AssertEqual(new Uri("https://img.example.test/bangumi-common.jpg"), candidates[0].Metadata.CoverImages[0].PreferredDisplayUri);
}

static async Task ExternalMetadataSearchMapsVgmdbAlbumResults()
{
    var toc = new CdTableOfContents(1, 2, 25239, [150, 12685]);
    var handler = new FakeHttpMessageHandler(request =>
    {
        if (request.RequestUri?.AbsolutePath == "/v1/devices/register")
        {
            return new HttpResponseMessage(HttpStatusCode.OK)
            {
                Content = new StringContent("""{ "deviceId": "device_desktop_test", "deviceToken": "test-token", "expiresAt": "2026-01-01T00:00:00Z" }""")
            };
        }

        if (request.RequestUri?.AbsolutePath == "/v1/metadata/search")
        {
            return new HttpResponseMessage(HttpStatusCode.OK)
            {
                Content = new StringContent("""
                    {
                      "candidates": [
                        {
                          "source": "VGMdb",
                          "sourceId": "152612",
                          "title": "はよ、New World.",
                          "creatorName": "櫻川めぐ",
                          "kind": "music",
                          "tags": ["music", "anime"],
                          "releaseYear": 2025,
                          "coverImages": [
                            {
                              "imageUri": "https://media.example.test/vgmdb-full.jpg",
                              "thumbnailUri": "https://media.example.test/vgmdb-small.jpg",
                              "isFront": true,
                              "types": ["Front"]
                            }
                          ],
                          "tracks": [],
                          "score": 320,
                          "reason": "VGMdb search candidate"
                        }
                      ]
                    }
                    """)
            };
        }

        throw new InvalidOperationException($"Unexpected lookup {request.RequestUri}.");
    });

    using var httpClient = new HttpClient(handler);
    var service = new ExternalMetadataSearchService(httpClient, new Uri("https://audixa-api.example.test/"));

    var candidates = await service.SearchAsync("MDCD-0019", toc);

    AssertEqual(1, candidates.Count);
    AssertEqual("VGMdb", candidates[0].Metadata.Source);
    AssertEqual("152612", candidates[0].Metadata.SourceId);
    AssertEqual("はよ、New World.", candidates[0].Metadata.ReleaseTitle);
    AssertEqual("櫻川めぐ", candidates[0].Metadata.CreatorName);
    AssertEqual(2025, candidates[0].Metadata.ReleaseYear);
    AssertEqual(1, candidates[0].Metadata.CoverImages.Count);
    AssertEqual(new Uri("https://media.example.test/vgmdb-full.jpg"), candidates[0].Metadata.CoverImages[0].ImageUri);
    AssertEqual(new Uri("https://media.example.test/vgmdb-small.jpg"), candidates[0].Metadata.CoverImages[0].PreferredDisplayUri);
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

static async Task CoverArtServiceReturnsCoverCandidates()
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
                          "front": false,
                          "types": [ "Back" ],
                          "image": "https://cdn.example.test/release-back.jpg",
                          "thumbnails": {}
                        },
                        {
                          "front": true,
                          "types": [ "Front" ],
                          "image": "https://cdn.example.test/release-front.jpg",
                          "thumbnails": { "500": "https://cdn.example.test/release-front-500.jpg" }
                        }
                      ]
                    }
                    """)
            };
        }

        if (request.RequestUri?.AbsolutePath == "/release-group/group-a")
        {
            return new HttpResponseMessage(HttpStatusCode.OK)
            {
                Content = new StringContent("""
                    {
                      "images": [
                        {
                          "front": true,
                          "types": [ "Front" ],
                          "image": "https://cdn.example.test/group-front.jpg",
                          "thumbnails": {}
                        }
                      ]
                    }
                    """)
            };
        }

        return new HttpResponseMessage(HttpStatusCode.NotFound);
    });

    using var httpClient = new HttpClient(handler);
    var service = new CoverArtArchiveService(httpClient, new Uri("https://coverartarchive.org/"));

    var candidates = await service.LookupCandidatesAsync("release-a", "group-a");

    AssertEqual(3, candidates.Count);
    AssertEqual(new Uri("https://cdn.example.test/release-front.jpg"), candidates[0].Image.ImageUri);
    AssertEqual(true, candidates[0].IsDefault);
    AssertEqual(false, candidates.Skip(1).Any(candidate => candidate.IsDefault));
}

static void LocalFileImportKeepsSourceTitlesAndFolderIndexedImportLabels()
{
    var root = Path.Combine("C:", "source", "Whirlpool Complete Collection");
    var plan = LocalFileImportPlanner.CreateTrackPlan(
        root,
        [
            Path.Combine(root, "DISC2", "02_second.wav"),
            Path.Combine(root, "DISC1", "02_opening.wav"),
            Path.Combine(root, "DISC1", "01_theme.wav"),
            Path.Combine(root, "DISC2", "01_first.wav")
        ]);

    AssertEqual(4, plan.Count);
    AssertEqual(1, plan[0].DiscNumber);
    AssertEqual(1, plan[0].TrackNumber);
    AssertEqual("01_theme", plan[0].Title);
    AssertEqual("DISC1_01", plan[0].ImportTitle);
    AssertEqual(1, plan[1].DiscNumber);
    AssertEqual(2, plan[1].TrackNumber);
    AssertEqual("02_opening", plan[1].Title);
    AssertEqual("DISC1_02", plan[1].ImportTitle);
    AssertEqual(1, plan[2].DiscNumber);
    AssertEqual(3, plan[2].TrackNumber);
    AssertEqual("01_first", plan[2].Title);
    AssertEqual("DISC2_01", plan[2].ImportTitle);
    AssertEqual(1, plan[3].DiscNumber);
    AssertEqual(4, plan[3].TrackNumber);
    AssertEqual("02_second", plan[3].Title);
    AssertEqual("DISC2_02", plan[3].ImportTitle);
}

static void LocalFileImportUsesSourceFolderForRootFiles()
{
    var root = Path.Combine("C:", "source", "Single Work");
    var plan = LocalFileImportPlanner.CreateTrackPlan(
        root,
        [
            Path.Combine(root, "02_second.wav"),
            Path.Combine(root, "01_first.wav")
        ]);

    AssertEqual(2, plan.Count);
    AssertEqual(1, plan[0].DiscNumber);
    AssertEqual(1, plan[0].TrackNumber);
    AssertEqual("01_first", plan[0].Title);
    AssertEqual("Single Work_01", plan[0].ImportTitle);
    AssertEqual(1, plan[1].DiscNumber);
    AssertEqual(2, plan[1].TrackNumber);
    AssertEqual("02_second", plan[1].Title);
    AssertEqual("Single Work_02", plan[1].ImportTitle);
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
