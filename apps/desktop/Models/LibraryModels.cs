using System.Collections.ObjectModel;
using System.ComponentModel;
using System.Runtime.CompilerServices;
using System.Text.Json.Serialization;

namespace Audixa.Desktop.Models;

public sealed class LibraryWork : INotifyPropertyChanged
{
    private string? _coverAssetPath;

    public string Id { get; set; } = Guid.NewGuid().ToString("n");
    public string WorkTitle { get; set; } = "Untitled work";
    public string WorkKind { get; set; } = "other";
    public string CreatorName { get; set; } = "不明なクリエイター";
    public ObservableCollection<string> SearchAliases { get; set; } = [];
    public ObservableCollection<LibraryCreator> Creators { get; set; } = [];
    public ObservableCollection<string> Tags { get; set; } = [];
    public ObservableCollection<LibraryAsset> Assets { get; set; } = [];
    public string SourceKind { get; set; } = "cd";
    public string? Genre { get; set; }
    public int? Year { get; set; }
    public DateTimeOffset ImportedAt { get; set; } = DateTimeOffset.Now;
    public string? SourceDrive { get; set; }
    public string? CoverAssetPath
    {
        get => _coverAssetPath;
        set
        {
            if (string.Equals(_coverAssetPath, value, StringComparison.Ordinal))
            {
                return;
            }

            _coverAssetPath = value;
            OnPropertyChanged();
            OnPropertyChanged(nameof(CoverAssetUri));
            OnPropertyChanged(nameof(HasCoverAsset));
        }
    }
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

    public event PropertyChangedEventHandler? PropertyChanged;

    [JsonIgnore]
    public string? CoverAssetUri => string.IsNullOrWhiteSpace(CoverAssetPath)
        ? null
        : new Uri(CoverAssetPath).AbsoluteUri;

    [JsonIgnore]
    public bool HasCoverAsset => !string.IsNullOrWhiteSpace(CoverAssetPath);

    [JsonIgnore]
    public string WorkKindLabel => FormatWorkKind(WorkKind);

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
            void AddPart(string? value)
            {
                if (string.IsNullOrWhiteSpace(value))
                {
                    return;
                }

                var trimmed = value.Trim();
                if (parts.Any(part => string.Equals(part, trimmed, StringComparison.CurrentCultureIgnoreCase)))
                {
                    return;
                }

                parts.Add(trimmed);
            }

            var workKindLabel = FormatWorkKind(WorkKind);
            var workKindAliases = WorkKindDisplayAliases(WorkKind).ToList();
            var sourceKindLabel = FormatSourceKind(SourceKind);
            var sourceKindAliases = SourceKindDisplayAliases(SourceKind).ToList();
            AddPart(workKindLabel);

            if (!string.IsNullOrWhiteSpace(Genre) && !ContainsDisplayAlias(workKindAliases, Genre))
            {
                AddPart(Genre);
            }

            if (Year is not null)
            {
                AddPart(Year.Value.ToString());
            }

            AddPart(sourceKindLabel);

            var visibleTags = Tags
                .Where(tag => !string.Equals(tag, WorkKind, StringComparison.OrdinalIgnoreCase))
                .Where(tag => !ContainsDisplayAlias(workKindAliases, tag))
                .Where(tag => !string.Equals(tag, SourceKind, StringComparison.OrdinalIgnoreCase))
                .Where(tag => !ContainsDisplayAlias(sourceKindAliases, tag))
                .Distinct(StringComparer.CurrentCultureIgnoreCase)
                .Select(FormatDisplayTag)
                .Take(2)
                .ToList();
            if (visibleTags.Count > 0)
            {
                AddPart(string.Join(", ", visibleTags));
            }

            return string.Join(" · ", parts);
        }
    }

    public string TileSubtitleLine => $"{TrackCount} トラック · {CreatorLine}";

    public string CreatorLine
    {
        get
        {
            if (Creators.Count == 0)
            {
                return FormatDisplayCreator(CreatorName);
            }

            return string.Join(" · ", Creators.Select(creator => FormatDisplayCreator(creator.Name)));
        }
    }

    public static string FormatDisplayCreator(string? creatorName)
    {
        var trimmed = creatorName?.Trim();
        return string.IsNullOrWhiteSpace(trimmed) ||
            string.Equals(trimmed, "Unknown creator", StringComparison.OrdinalIgnoreCase)
            ? "不明なクリエイター"
            : trimmed;
    }

    public static string FormatWorkKind(string? kind)
    {
        return kind switch
        {
            "music" => "音楽",
            "spoken_word" => "朗読",
            "drama" => "ドラマ",
            "asmr" => "ASMR",
            "audiobook" => "オーディオブック",
            "sound_effect" => "効果音",
            "other" => "その他",
            _ => "その他"
        };
    }

    private static IEnumerable<string> WorkKindDisplayAliases(string? kind)
    {
        yield return FormatWorkKind(kind);

        switch (kind)
        {
            case "music":
                yield return "Music";
                break;
            case "spoken_word":
                yield return "Spoken word";
                break;
            case "drama":
                yield return "Drama";
                break;
            case "asmr":
                yield return "ASMR";
                break;
            case "audiobook":
                yield return "Audiobook";
                break;
            case "sound_effect":
                yield return "Sound effect";
                break;
            default:
                yield return "Other";
                break;
        }
    }

    public static string FormatSourceKind(string? sourceKind)
    {
        return sourceKind switch
        {
            "cd" => "CD",
            "local_files" => "ローカルファイル",
            "dlsite" => "DLsite",
            "dmm" => "DMM",
            "other" => "その他のソース",
            _ => "その他のソース"
        };
    }

    private static IEnumerable<string> SourceKindDisplayAliases(string? sourceKind)
    {
        yield return FormatSourceKind(sourceKind);

        switch (sourceKind)
        {
            case "local_files":
                yield return "Local files";
                break;
            case "other":
            default:
                yield return "Other source";
                break;
        }
    }

    private static bool ContainsDisplayAlias(IEnumerable<string> aliases, string value)
    {
        return aliases.Any(alias => string.Equals(alias, value, StringComparison.CurrentCultureIgnoreCase));
    }

    // Capture mutable UI data before a background save. Do not retain XAML subscribers.
    internal LibraryWork Snapshot()
    {
        var work = (LibraryWork)MemberwiseClone();
        work.PropertyChanged = null;
        work.SearchAliases = new(SearchAliases);
        work.Creators = new(Creators.Select(item => item.Snapshot()));
        work.Tags = new(Tags);
        work.Assets = new(Assets.Select(item => item.Snapshot()));
        work.Tracks = new(Tracks.Select(item => item.Snapshot()));
        work.PlaybackHistory = new(PlaybackHistory.Select(item => item.Snapshot()));
        work.Bookmarks = new(Bookmarks.Select(item => item.Snapshot()));
        return work;
    }

    internal void NotifyTileChanged()
    {
        OnPropertyChanged(nameof(WorkTitle));
        OnPropertyChanged(nameof(WorkKindLabel));
        OnPropertyChanged(nameof(TileSubtitleLine));
    }

    private void OnPropertyChanged([CallerMemberName] string? propertyName = null)
    {
        PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(propertyName));
    }

    public static string FormatDisplayTag(string tag)
    {
        return tag.Trim().ToLowerInvariant() switch
        {
            "j-pop" => "J-POP",
            "band" => "バンド",
            "rock" => "ロック",
            "anime" => "アニメ",
            "cd-import" => "CD取り込み",
            "music" or "song" => "音楽",
            "spoken-word" or "spoken_word" => "朗読",
            "drama" or "drama-cd" or "drama_cd" => "ドラマ",
            "asmr" => "ASMR",
            "audiobook" => "オーディオブック",
            "sound-effect" or "sound_effect" => "効果音",
            "local-file" or "local_files" => "ローカルファイル",
            _ => tag.Trim()
        };
    }

}

public sealed class LibraryCreator
{
    public string Id { get; set; } = "creator_" + Guid.NewGuid().ToString("n");
    public string Name { get; set; } = "不明なクリエイター";

    internal LibraryCreator Snapshot() => (LibraryCreator)MemberwiseClone();
}

public sealed class LibraryAsset
{
    public string Id { get; set; } = "asset_" + Guid.NewGuid().ToString("n");
    public string Kind { get; set; } = "audio";
    public string Path { get; set; } = "";
    public string DriveFileId { get; set; } = "";
    public string FileName { get; set; } = "";
    public long ByteLength { get; set; }

    internal LibraryAsset Snapshot() => (LibraryAsset)MemberwiseClone();
}

public sealed class LibraryTrack
{
    public string Id { get; set; } = Guid.NewGuid().ToString("n");
    public int DiscNumber { get; set; } = 1;
    public int TrackNumber { get; set; }
    public string Title { get; set; } = "";
    public string CreatorName { get; set; } = "";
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

    internal LibraryTrack Snapshot()
    {
        var track = (LibraryTrack)MemberwiseClone();
        track.SearchAliases = new(SearchAliases);
        track.PlaybackHistory = new(PlaybackHistory.Select(item => item.Snapshot()));
        track.Bookmarks = new(Bookmarks.Select(item => item.Snapshot()));
        return track;
    }

    [JsonIgnore]
    public bool ShowDiscNumber { get; set; }

    [JsonIgnore]
    public string DiscTrackNumberText => ShowDiscNumber ? $"DISC{DiscNumber}-{TrackNumber:00}" : TrackNumber.ToString("00");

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

    internal LibraryPlaybackEvent Snapshot() => (LibraryPlaybackEvent)MemberwiseClone();
}

public sealed class LibraryBookmark
{
    public string Id { get; set; } = "bookmark_" + Guid.NewGuid().ToString("n");
    public string TrackId { get; set; } = "";
    public int PositionSeconds { get; set; }
    public string Title { get; set; } = "";
    public DateTimeOffset CreatedAt { get; set; } = DateTimeOffset.Now;

    internal LibraryBookmark Snapshot() => (LibraryBookmark)MemberwiseClone();
}
