using System.Collections.ObjectModel;
using System.Text.Json.Serialization;

namespace Audixa.Desktop.Models;

public sealed class LibraryRelease
{
    public string Id { get; set; } = Guid.NewGuid().ToString("n");
    public string WorkTitle { get; set; } = "Untitled work";
    public string WorkKind { get; set; } = "other";
    public string ReleaseTitle { get; set; } = "Untitled release";
    public string CreatorName { get; set; } = "Unknown creator";
    public string Description { get; set; } = "";
    public ObservableCollection<string> SearchAliases { get; set; } = [];
    public ObservableCollection<LibraryCreator> Creators { get; set; } = [];
    public ObservableCollection<string> Tags { get; set; } = [];
    public ObservableCollection<LibraryAsset> Assets { get; set; } = [];
    public string ReleaseKind { get; set; } = "CD";
    public string? Genre { get; set; }
    public int? ReleaseYear { get; set; }
    public DateTimeOffset ImportedAt { get; set; } = DateTimeOffset.Now;
    public string? SourceDrive { get; set; }
    public string? CoverAssetPath { get; set; }
    public ObservableCollection<LibraryTrack> Tracks { get; set; } = [];
    public bool IsFavorite { get; set; }
    public int PlayCount { get; set; }
    public int SkipCount { get; set; }
    public string? LastPlayedTrackId { get; set; }
    public int PlaybackPositionSeconds { get; set; }
    public DateTimeOffset? LastPlayedAt { get; set; }
    public DateTimeOffset? LastSkippedAt { get; set; }
    public ObservableCollection<LibraryPlaybackEvent> PlaybackHistory { get; set; } = [];
    public ObservableCollection<LibraryBookmark> Bookmarks { get; set; } = [];
    public ObservableCollection<LibraryMemo> Memos { get; set; } = [];

    [JsonIgnore]
    public string? CoverAssetUri => string.IsNullOrWhiteSpace(CoverAssetPath)
        ? null
        : new Uri(CoverAssetPath).AbsoluteUri;

    public int TrackCount => Tracks.Count;

    public TimeSpan TotalDuration => TimeSpan.FromSeconds(Tracks.Sum(track => track.DurationSeconds));

    public string TotalDurationText
    {
        get
        {
            var total = TotalDuration;
            if (total.TotalHours >= 1)
            {
                return $"{(int)total.TotalHours}:{total.Minutes:00}:{total.Seconds:00}";
            }

            return $"{(int)total.TotalMinutes}:{total.Seconds:00}";
        }
    }

    public string ImportedAgeText
    {
        get
        {
            var age = DateTimeOffset.Now - ImportedAt;
            if (age.TotalDays < 1)
            {
                return "Today";
            }

            if (age.TotalDays < 7)
            {
                return $"{(int)age.TotalDays} days ago";
            }

            if (age.TotalDays < 90)
            {
                return $"{(int)(age.TotalDays / 7)} weeks ago";
            }

            return ImportedAt.ToString("yyyy/MM/dd");
        }
    }

    public string MetadataLine
    {
        get
        {
            var parts = new List<string>();
            parts.Add(FormatWorkKind(WorkKind));

            if (!string.IsNullOrWhiteSpace(Genre))
            {
                parts.Add(Genre);
            }

            if (ReleaseYear is not null)
            {
                parts.Add(ReleaseYear.Value.ToString());
            }

            parts.Add(ReleaseKind);
            if (Tags.Count > 0)
            {
                parts.Add(string.Join(", ", Tags.Take(3)));
            }

            return string.Join(" · ", parts);
        }
    }

    public string CreatorLine
    {
        get
        {
            if (Creators.Count == 0)
            {
                return CreatorName;
            }

            return string.Join(" · ", Creators.Select(creator =>
            {
                var roles = creator.Roles.Count == 0 ? "other" : string.Join("/", creator.Roles);
                return $"{creator.Name} ({roles})";
            }));
        }
    }

    public static string FormatWorkKind(string? kind)
    {
        return kind switch
        {
            "music" => "Music",
            "spoken_word" => "Spoken word",
            "drama" => "Drama",
            "asmr" => "ASMR",
            "audiobook" => "Audiobook",
            "sound_effect" => "Sound effect",
            "other" => "Other",
            _ => "Other"
        };
    }
}

public sealed class LibraryCreator
{
    public string Id { get; set; } = "creator_" + Guid.NewGuid().ToString("n");
    public string Name { get; set; } = "Unknown creator";
    public ObservableCollection<string> Roles { get; set; } = ["other"];
}

public sealed class LibraryAsset
{
    public string Id { get; set; } = "asset_" + Guid.NewGuid().ToString("n");
    public string Kind { get; set; } = "metadata";
    public string Path { get; set; } = "";
    public string StorageKey { get; set; } = "";
    public string Sha256 { get; set; } = "";
    public string MimeType { get; set; } = "application/octet-stream";
    public long ByteLength { get; set; }
}

public sealed class LibraryTrack
{
    public string Id { get; set; } = Guid.NewGuid().ToString("n");
    public int DiscNumber { get; set; } = 1;
    public int TrackNumber { get; set; }
    public string Title { get; set; } = "";
    public string CreatorName { get; set; } = "";
    public string Description { get; set; } = "";
    public ObservableCollection<string> SearchAliases { get; set; } = [];
    public int DurationSeconds { get; set; }
    public string AssetPath { get; set; } = "";
    public bool IsFavorite { get; set; }
    public int PlayCount { get; set; }
    public int SkipCount { get; set; }
    public int PlaybackPositionSeconds { get; set; }
    public DateTimeOffset? LastPlayedAt { get; set; }
    public DateTimeOffset? LastSkippedAt { get; set; }
    public ObservableCollection<LibraryPlaybackEvent> PlaybackHistory { get; set; } = [];
    public ObservableCollection<LibraryBookmark> Bookmarks { get; set; } = [];
    public ObservableCollection<LibraryMemo> Memos { get; set; } = [];

    public string DurationText
    {
        get
        {
            var duration = TimeSpan.FromSeconds(DurationSeconds);
            if (duration.TotalHours >= 1)
            {
                return $"{(int)duration.TotalHours}:{duration.Minutes:00}:{duration.Seconds:00}";
            }

            return $"{duration.Minutes}:{duration.Seconds:00}";
        }
    }
}

public sealed class LibraryPlaybackEvent
{
    public string Id { get; set; } = "event_" + Guid.NewGuid().ToString("n");
    public string TrackId { get; set; } = "";
    public int PositionSeconds { get; set; }
    public DateTimeOffset OccurredAt { get; set; } = DateTimeOffset.Now;
    public string Kind { get; set; } = "play";
}

public sealed class LibraryBookmark
{
    public string Id { get; set; } = "bookmark_" + Guid.NewGuid().ToString("n");
    public string TrackId { get; set; } = "";
    public int PositionSeconds { get; set; }
    public string Title { get; set; } = "";
    public string Note { get; set; } = "";
    public DateTimeOffset CreatedAt { get; set; } = DateTimeOffset.Now;
}

public sealed class LibraryMemo
{
    public string Id { get; set; } = "memo_" + Guid.NewGuid().ToString("n");
    public string TrackId { get; set; } = "";
    public int PositionSeconds { get; set; }
    public string Text { get; set; } = "";
    public DateTimeOffset CreatedAt { get; set; } = DateTimeOffset.Now;
}
