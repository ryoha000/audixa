using System.Net;
using System.Text.Json;
using Audixa.Desktop.Models;
using Audixa.Desktop.Services;

Environment.SetEnvironmentVariable(
    "AUDIXA_DATA_ROOT",
    Path.Combine(Path.GetTempPath(), "Audixa.Desktop.Tests", Guid.NewGuid().ToString("n")));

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
    ("Local file import uses source folder for root files", () => RunSync(LocalFileImportUsesSourceFolderForRootFiles)),
    ("Work merge combines tracks in disc and track order", () => RunSync(WorkMergeCombinesTracksInDiscAndTrackOrder)),
    ("Work merge rejects duplicate disc track positions", () => RunSync(WorkMergeRejectsDuplicateDiscTrackPositions)),
    ("Store import classifier recognizes DLsite work URLs", () => RunSync(StoreImportClassifierRecognizesDlsiteWorkUrls)),
    ("Store import classifier recognizes DMM work URLs", () => RunSync(StoreImportClassifierRecognizesDmmWorkUrls)),
    ("DLsite audio export parser maps synthetic works to library metadata", () => RunSync(DlsiteAudioExportParserMapsSyntheticWorksToLibraryMetadata)),
    ("Store audio export parser maps synthetic DMM works with deterministic ids", () => RunSync(StoreAudioExportParserMapsSyntheticDmmWorksWithDeterministicIds)),
    ("Store audio import classifier deduplicates format variants", () => RunSync(StoreAudioImportClassifierDeduplicatesFormatVariants)),
    ("Store audio import classifier reports duplicate reasons", () => RunSync(StoreAudioImportClassifierReportsDuplicateReasons)),
    ("Store audio import classifier deduplicates store voice variants", () => RunSync(StoreAudioImportClassifierDeduplicatesStoreVoiceVariants)),
    ("Store audio import classifier deduplicates numbered effect folders", () => RunSync(StoreAudioImportClassifierDeduplicatesNumberedEffectFolders)),
    ("Store audio import classifier deduplicates repeated track leaves", () => RunSync(StoreAudioImportClassifierDeduplicatesRepeatedTrackLeaves)),
    ("Store audio import classifier keeps bonus content separate", () => RunSync(StoreAudioImportClassifierKeepsBonusContentSeparate)),
    ("Encrypted Drive blob codec round trips chunked data", EncryptedDriveBlobCodecRoundTripsChunkedData),
    ("Encrypted Drive blob codec rejects tampered data", EncryptedDriveBlobCodecRejectsTamperedData)
};

var activeTests = tests.AsEnumerable();
if (Environment.GetEnvironmentVariable("AUDIXA_TEST_STORE_ZIPS") == "1")
{
    activeTests = activeTests.Append(("Store audio import classifier handles local store zips", () => RunSync(StoreAudioImportClassifierHandlesLocalStoreZips)));
}

foreach (var test in activeTests)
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
            AssertEqual<string?>(null, request.Headers.Authorization?.ToString());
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

static void WorkMergeCombinesTracksInDiscAndTrackOrder()
{
    var target = new LibraryWork
    {
        Id = "work_target",
        WorkTitle = "Test soundtrack",
        SourceKind = "cd",
        CreatorName = "Test creator",
        Creators = [new LibraryCreator { Id = "creator_test", Name = "Test creator" }],
        Tracks =
        [
            new LibraryTrack { Id = "track_disc1_02", DiscNumber = 1, TrackNumber = 2, Title = "D1-02" },
            new LibraryTrack { Id = "track_disc1_01", DiscNumber = 1, TrackNumber = 1, Title = "D1-01" }
        ]
    };
    var source = new LibraryWork
    {
        Id = "work_source",
        WorkTitle = "Test soundtrack",
        SourceKind = "cd",
        CreatorName = "Test creator",
        Creators = [new LibraryCreator { Id = "creator_test", Name = "Test creator" }],
        Tracks =
        [
            new LibraryTrack { Id = "track_disc2_01", DiscNumber = 2, TrackNumber = 1, Title = "D2-01" }
        ]
    };

    var merged = WorkMergeService.CreateMergedWork(target, [source]);

    AssertEqual("work_target", merged.Id);
    AssertEqual(3, merged.Tracks.Count);
    AssertEqual("track_disc1_01", merged.Tracks[0].Id);
    AssertEqual("track_disc1_02", merged.Tracks[1].Id);
    AssertEqual("track_disc2_01", merged.Tracks[2].Id);
    AssertEqual(2, merged.Tracks.Select(track => track.DiscNumber).Distinct().Count());
}

static void WorkMergeRejectsDuplicateDiscTrackPositions()
{
    var target = new LibraryWork
    {
        Id = "work_target",
        WorkTitle = "Test soundtrack",
        Tracks = [new LibraryTrack { Id = "track_a", DiscNumber = 1, TrackNumber = 1 }]
    };
    var source = new LibraryWork
    {
        Id = "work_source",
        WorkTitle = "Test soundtrack",
        Tracks = [new LibraryTrack { Id = "track_b", DiscNumber = 1, TrackNumber = 1 }]
    };

    try
    {
        WorkMergeService.CreateMergedWork(target, [source]);
    }
    catch (InvalidOperationException ex) when (ex.Message.Contains("DISC 1-01", StringComparison.Ordinal))
    {
        return;
    }

    throw new InvalidOperationException("Expected duplicate disc track positions to be rejected.");
}

static void StoreImportClassifierRecognizesDlsiteWorkUrls()
{
    var classified = StoreImportUrlClassifier.TryClassify(
        new Uri("https://www.dlsite.com/maniax/work/=/product_id/RJ123456.html?locale=ja_JP"),
        out var reference);

    AssertEqual(true, classified);
    AssertEqual("dlsite", reference.SourceKind);
    AssertEqual("RJ123456", reference.ExternalWorkId);
    AssertEqual("https://www.dlsite.com/maniax/work/=/product_id/RJ123456.html", reference.WorkUrl.AbsoluteUri.TrimEnd('/'));
}

static void StoreImportClassifierRecognizesDmmWorkUrls()
{
    var classified = StoreImportUrlClassifier.TryClassify(
        new Uri("https://www.dmm.co.jp/dc/doujin/-/detail/=/cid=d_123456/?utm_source=test"),
        out var reference);

    AssertEqual(true, classified);
    AssertEqual("dmm", reference.SourceKind);
    AssertEqual("d_123456", reference.ExternalWorkId);
    AssertEqual("https://www.dmm.co.jp/dc/doujin/-/detail/=/cid=d_123456/", reference.WorkUrl.AbsoluteUri);
}

static void DlsiteAudioExportParserMapsSyntheticWorksToLibraryMetadata()
{
    var metadata = DlsiteAudioExportParser.Parse("""
        {
          "sourceKind": "dlsite",
          "works": [
            {
              "sourceKind": "dlsite",
              "externalWorkId": "RJ123456",
              "workUrl": "https://www.dlsite.com/maniax/work/=/product_id/RJ123456.html",
              "title": "Synthetic Audio Work",
              "creators": [
                { "id": "RG00001", "name": "Synthetic Circle", "role": "circle" }
              ],
              "workKind": "asmr",
              "tags": ["dlsite", "asmr", "WAV"],
              "releaseYear": 2026,
              "coverImageUri": "https://img.example.test/RJ123456.jpg"
            }
          ]
        }
        """);

    AssertEqual(1, metadata.Count);
    AssertEqual("RJ123456", metadata[0].ExternalWorkId);
    AssertEqual("Synthetic Audio Work", metadata[0].Title);
    AssertEqual("Synthetic Circle", metadata[0].Creators[0].Name);

    var work = DlsiteAudioExportParser.ToLibraryWork(metadata[0], DateTimeOffset.Parse("2026-07-04T00:00:00Z"));
    AssertEqual("work_dlsite_rj123456", work.Id);
    AssertEqual("track_dlsite_rj123456_001", DlsiteAudioExportParser.CreateLibraryTrackId("dlsite", "RJ123456", 1));
    AssertEqual("dlsite", work.SourceKind);
    AssertEqual("asmr", work.WorkKind);
    AssertEqual("Synthetic Audio Work", work.WorkTitle);
    AssertEqual("Synthetic Circle", work.CreatorName);
    AssertEqual(2026, work.Year);
    AssertEqual(true, work.SearchAliases.Contains("RJ123456"));
    AssertEqual(true, work.Tags.Contains("dlsite"));
}

static void StoreAudioExportParserMapsSyntheticDmmWorksWithDeterministicIds()
{
    var metadata = DlsiteAudioExportParser.Parse("""
        {
          "sourceKind": "dmm",
          "works": [
            {
              "sourceKind": "dmm",
              "externalWorkId": "d_123456",
              "workUrl": "https://www.dmm.co.jp/dc/doujin/-/detail/=/cid=d_123456/",
              "title": "Synthetic DMM Audio Work",
              "creators": [
                { "name": "Synthetic Brand", "role": "circle" }
              ],
              "workKind": "asmr",
              "tags": ["dmm", "asmr"],
              "releaseYear": 2026
            }
          ]
        }
        """);

    AssertEqual(1, metadata.Count);
    var work = DlsiteAudioExportParser.ToLibraryWork(metadata[0], DateTimeOffset.Parse("2026-07-04T00:00:00Z"));
    AssertEqual("work_dmm_d_123456", work.Id);
    AssertEqual("track_dmm_d_123456_001", DlsiteAudioExportParser.CreateLibraryTrackId("dmm", "d_123456", 1));
    AssertEqual("dmm", work.SourceKind);
    AssertEqual("Synthetic DMM Audio Work", work.WorkTitle);
}

static void StoreAudioImportClassifierDeduplicatesFormatVariants()
{
    var selected = StoreAudioImportClassifier.SelectDistinctAudioSources([
        StoreTrackImportSource.FromZipEntry("work.zip", "WAV/Track01.wav", "Track01.wav", 1_000_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "MP3/Track01.mp3", "Track01.mp3", 100_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "FLAC/Track02.flac", "Track02.flac", 600_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "MP3/Track02.mp3", "Track02.mp3", 90_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "SEなし/Track03.mp3", "Track03.mp3", 90_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "SEあり/Track03.mp3", "Track03.mp3", 95_000_000)
    ]);

    AssertEqual(3, selected.Count);
    AssertEqual("MP3/Track01.mp3", selected[0].ZipEntryName);
    AssertEqual("FLAC/Track02.flac", selected[1].ZipEntryName);
    AssertEqual("SEあり/Track03.mp3", selected[2].ZipEntryName);
}

static void StoreAudioImportClassifierReportsDuplicateReasons()
{
    var classified = StoreAudioImportClassifier.ClassifyAudioSources([
        StoreTrackImportSource.FromZipEntry("work.zip", "WAV/Track01.wav", "Track01.wav", 1_000_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "MP3/Track01.mp3", "Track01.mp3", 100_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "SEなし/Track02.mp3", "Track02.mp3", 90_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "SEあり/Track02.mp3", "Track02.mp3", 95_000_000)
    ]);

    AssertEqual(4, classified.Count);
    AssertEqual(false, AssertNotNull(classified.FirstOrDefault(item => item.Source.ZipEntryName == "WAV/Track01.wav")).Selected);
    AssertEqual("duplicate_format_variant", AssertNotNull(classified.FirstOrDefault(item => item.Source.ZipEntryName == "WAV/Track01.wav")).Reason);
    AssertEqual(true, AssertNotNull(classified.FirstOrDefault(item => item.Source.ZipEntryName == "MP3/Track01.mp3")).Selected);
    AssertEqual(false, AssertNotNull(classified.FirstOrDefault(item => item.Source.ZipEntryName == "SEなし/Track02.mp3")).Selected);
    AssertEqual("duplicate_effect_variant", AssertNotNull(classified.FirstOrDefault(item => item.Source.ZipEntryName == "SEなし/Track02.mp3")).Reason);
    AssertEqual(true, AssertNotNull(classified.FirstOrDefault(item => item.Source.ZipEntryName == "SEあり/Track02.mp3")).Selected);
}

static void StoreAudioImportClassifierDeduplicatesStoreVoiceVariants()
{
    var selected = StoreAudioImportClassifier.SelectDistinctAudioSources([
        StoreTrackImportSource.FromZipEntry("work.zip", "flac/Track03.flac", "Track03.flac", 800_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "flac/Track03(効果音無し).flac", "Track03(効果音無し).flac", 790_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "flac/Track03(反転).flac", "Track03(反転).flac", 800_000_001),
        StoreTrackImportSource.FromZipEntry("work.zip", "wav/Track04.wav", "Track04.wav", 1_000_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "wav/Track04_声のみver.wav", "Track04_声のみver.wav", 900_000_000)
    ]);

    AssertEqual(2, selected.Count);
    AssertEqual("flac/Track03.flac", selected[0].ZipEntryName);
    AssertEqual("wav/Track04.wav", selected[1].ZipEntryName);
}

static void StoreAudioImportClassifierDeduplicatesNumberedEffectFolders()
{
    var selected = StoreAudioImportClassifier.SelectDistinctAudioSources([
        StoreTrackImportSource.FromZipEntry("work.zip", "作品/1：音声ファイル＿SEあり版/1：WAV/TR1：イントロ.wav", "TR1：イントロ.wav", 60_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "作品/1：音声ファイル＿SEあり版/2：MP3/TR1：イントロ.mp3", "TR1：イントロ.mp3", 4_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "作品/2：音声ファイル＿SEなし版/1：WAV＿SEなし/TR1（SEなし）：イントロ.wav", "TR1（SEなし）：イントロ.wav", 60_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "作品/2：音声ファイル＿SEなし版/2：MP3＿SEなし/TR1（SEなし）：イントロ.mp3", "TR1（SEなし）：イントロ.mp3", 4_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "作品/1：音声ファイル＿SEあり版/2：MP3/TR2：本編.mp3", "TR2：本編.mp3", 20_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "作品/2：音声ファイル＿SEなし版/2：MP3＿SEなし/TR2（SEなし）：本編.mp3", "TR2（SEなし）：本編.mp3", 18_000_000)
    ]);

    AssertEqual(2, selected.Count);
    AssertEqual("作品/1：音声ファイル＿SEあり版/2：MP3/TR1：イントロ.mp3", selected[0].ZipEntryName);
    AssertEqual("作品/1：音声ファイル＿SEあり版/2：MP3/TR2：本編.mp3", selected[1].ZipEntryName);
}

static void StoreAudioImportClassifierDeduplicatesRepeatedTrackLeaves()
{
    var selected = StoreAudioImportClassifier.SelectDistinctAudioSources([
        StoreTrackImportSource.FromZipEntry("work.zip", "archive-a/mp3/Track01 Main.mp3", "Track01 Main.mp3", 10_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "archive-b/mp3/Track01 Main.mp3", "Track01 Main.mp3", 10_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "archive-a/声のみ/Track02 Scene.mp3", "Track02 Scene.mp3", 8_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "archive-b/通常/Track02 Scene.mp3", "Track02 Scene.mp3", 9_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "archive-a/wav/Track03 Extra.wav", "Track03 Extra.wav", 100_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "archive-b/mp3/03 Extra.mp3", "03 Extra.mp3", 10_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "archive-a/通常/04.mp3", "04.mp3", 11_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "archive-b/声のみ/04_声のみ.mp3", "04_声のみ.mp3", 11_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "archive-a/normal/05.mp3", "05.mp3", 12_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "archive-b/voice only/05_voice only.mp3", "05_voice only.mp3", 12_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "archive-a/通常/06.wav", "06.wav", 40_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "archive-b/音量抑えめ/06.wav", "06.wav", 40_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "archive-a/特典/01.mp3", "01.mp3", 3_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "archive-a/本編/01.mp3", "01.mp3", 4_000_000)
    ]);

    AssertEqual(8, selected.Count);
    AssertEqual(true, selected.Any(item => item.ZipEntryName == "archive-a/mp3/Track01 Main.mp3"));
    AssertEqual(true, selected.Any(item => item.ZipEntryName == "archive-b/通常/Track02 Scene.mp3"));
    AssertEqual(true, selected.Any(item => item.ZipEntryName == "archive-b/mp3/03 Extra.mp3"));
    AssertEqual(true, selected.Any(item => item.ZipEntryName == "archive-a/通常/04.mp3"));
    AssertEqual(true, selected.Any(item => item.ZipEntryName == "archive-a/normal/05.mp3"));
    AssertEqual(true, selected.Any(item => item.ZipEntryName == "archive-a/通常/06.wav"));
    AssertEqual(true, selected.Any(item => item.ZipEntryName == "archive-a/本編/01.mp3"));
    AssertEqual(true, selected.Any(item => item.ZipEntryName == "archive-a/特典/01.mp3"));
}

static void StoreAudioImportClassifierKeepsBonusContentSeparate()
{
    var selected = StoreAudioImportClassifier.SelectDistinctAudioSources([
        StoreTrackImportSource.FromZipEntry("work.zip", "wav/本編/01.wav", "01.wav", 1_000_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "mp3/本編/01.mp3", "01.mp3", 100_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "wav/特典/01.wav", "01.wav", 500_000_000),
        StoreTrackImportSource.FromZipEntry("work.zip", "mp3/特典/01.mp3", "01.mp3", 50_000_000)
    ]);

    AssertEqual(2, selected.Count);
    AssertEqual("mp3/本編/01.mp3", selected[0].ZipEntryName);
    AssertEqual("mp3/特典/01.mp3", selected[1].ZipEntryName);
}

static async Task EncryptedDriveBlobCodecRoundTripsChunkedData()
{
    var key = EncryptedDriveBlobCodec.CreateKey();
    var plaintext = Enumerable.Range(0, EncryptedDriveBlobCodec.MaxChunkPlaintextBytes + 12345)
        .Select(index => (byte)(index % 251))
        .ToArray();
    using var input = new MemoryStream(plaintext);
    using var encrypted = new MemoryStream();
    await EncryptedDriveBlobCodec.EncryptAsync(input, encrypted, key);
    AssertEqual(true, encrypted.Length > plaintext.Length);

    encrypted.Position = 0;
    AssertEqual(true, await EncryptedDriveBlobCodec.HasMagicAsync(encrypted));

    encrypted.Position = 0;
    using var decrypted = new MemoryStream();
    await EncryptedDriveBlobCodec.DecryptAsync(encrypted, decrypted, key);
    AssertEqual(Convert.ToHexString(plaintext), Convert.ToHexString(decrypted.ToArray()));
}

static async Task EncryptedDriveBlobCodecRejectsTamperedData()
{
    var key = EncryptedDriveBlobCodec.CreateKey();
    using var input = new MemoryStream([1, 2, 3, 4, 5]);
    using var encrypted = new MemoryStream();
    await EncryptedDriveBlobCodec.EncryptAsync(input, encrypted, key);
    var bytes = encrypted.ToArray();
    bytes[^1] ^= 0x80;

    try
    {
        using var tampered = new MemoryStream(bytes);
        using var output = new MemoryStream();
        await EncryptedDriveBlobCodec.DecryptAsync(tampered, output, key);
    }
    catch (InvalidDataException)
    {
        return;
    }

    throw new InvalidOperationException("Expected tampered encrypted blob to fail authentication.");
}

static void StoreAudioImportClassifierHandlesLocalStoreZips()
{
    var root = Environment.GetEnvironmentVariable("AUDIXA_STORE_BROWSER_ROOT");
    if (string.IsNullOrWhiteSpace(root) || !Directory.Exists(root))
    {
        throw new InvalidOperationException("AUDIXA_STORE_BROWSER_ROOT is required for local store ZIP classification.");
    }

    var zipPaths = Directory.EnumerateFiles(root, "*.zip", SearchOption.AllDirectories)
        .Concat(Directory.Exists(@"G:\Audixa\manual-downloads")
            ? Directory.EnumerateFiles(@"G:\Audixa\manual-downloads", "*.zip", SearchOption.AllDirectories)
            : [])
        .Distinct(StringComparer.OrdinalIgnoreCase)
        .ToList();

    var zipCount = 0;
    var audioCount = 0;
    var selectedCount = 0;
    var zeroSelectionCount = 0;
    var suspiciousCount = 0;
    var errorCount = 0;
    foreach (var zipPath in zipPaths)
    {
        try
        {
            var sources = StoreAudioImportClassifier.ReadAudioEntriesFromZip(zipPath, IsStoreAudioTestFile);
            var selected = StoreAudioImportClassifier.SelectDistinctAudioSources(sources);
            zipCount++;
            audioCount += sources.Count;
            selectedCount += selected.Count;
            if (sources.Count > 0 && selected.Count == 0)
            {
                zeroSelectionCount++;
            }

            if (sources.Count >= 10 && selected.Count <= Math.Max(1, sources.Count / 10))
            {
                suspiciousCount++;
            }
        }
        catch
        {
            errorCount++;
        }
    }

    Console.WriteLine($"STORE_ZIP_CLASSIFICATION zips={zipCount} audio={audioCount} selected={selectedCount} dropped={audioCount - selectedCount} zero={zeroSelectionCount} suspicious={suspiciousCount} errors={errorCount}");
    AssertEqual(0, errorCount);
    AssertEqual(0, zeroSelectionCount);
    AssertEqual(0, suspiciousCount);
}

static bool IsStoreAudioTestFile(string path)
{
    return Path.GetExtension(path).ToLowerInvariant() is ".wav" or ".flac" or ".opus" or ".ogg" or ".mp3" or ".m4a" or ".aac" or ".wma";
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
