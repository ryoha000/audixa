using System.Collections.ObjectModel;
using Audixa.Desktop.Models;
using Audixa.Desktop.Services;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media.Imaging;
using Windows.Media.Core;
using Windows.Media.Playback;

namespace Audixa.Desktop;

public sealed partial class MainPage : Page
{
    private readonly LibraryStore _libraryStore = new();
    private readonly CdRippingService _cdRippingService = new();
    private readonly MusicBrainzDiscMetadataService _discMetadataService = new();
    private readonly ExternalMetadataSearchService _externalMetadataSearchService = new();
    private readonly CoverArtArchiveService _coverArtService = new();
    private readonly ObservableCollection<LibraryRelease> _releases = [];
    private readonly ObservableCollection<LibraryTrack> _leftTracks = [];
    private readonly ObservableCollection<LibraryTrack> _rightTracks = [];

    private LibraryRelease? _selectedRelease;
    private List<LibraryTrack> _playQueue = [];
    private int _playQueueIndex = -1;

    public MainPage()
    {
        InitializeComponent();

        var mediaPlayer = new MediaPlayer();
        mediaPlayer.MediaEnded += MediaPlayer_MediaEnded;
        PlayerElement.SetMediaPlayer(mediaPlayer);

        RecentReleasesView.ItemsSource = _releases;
        LeftTrackList.ItemsSource = _leftTracks;
        RightTrackList.ItemsSource = _rightTracks;

        Loaded += MainPage_Loaded;
    }

    private async void MainPage_Loaded(object sender, RoutedEventArgs e)
    {
        await LoadLibraryAsync();
    }

    private async Task LoadLibraryAsync()
    {
        SetStatus("ライブラリを読み込み中");
        _releases.Clear();

        var releases = await _libraryStore.LoadAsync();
        foreach (var release in releases)
        {
            _releases.Add(release);
        }

        UpdateLibrarySummary();
        SelectRelease(_releases.FirstOrDefault());
        SetStatus("待機中");
    }

    private void RecentReleasesView_ItemClick(object sender, ItemClickEventArgs e)
    {
        if (e.ClickedItem is LibraryRelease release)
        {
            SelectRelease(release);
        }
    }

    private async void RipButton_Click(object sender, RoutedEventArgs e)
    {
        await ImportCdAsync();
    }

    private async Task ImportCdAsync()
    {
        IReadOnlyList<CompactDiscDrive> drives;
        try
        {
            SetStatus("CDドライブを確認中");
            drives = _cdRippingService.GetAudioDiscDrives();
        }
        catch (Exception ex)
        {
            await ShowErrorAsync("CDドライブの確認に失敗しました", ex.Message);
            SetStatus("待機中");
            return;
        }

        if (drives.Count == 0)
        {
            await ShowMessageAsync(
                "オーディオCDが見つかりません",
                "オーディオCDを挿入してから再試行してください。データディスクと空のドライブは対象外です。");
            SetStatus("待機中");
            return;
        }

        var selectedDrive = drives[0];
        var defaultTitle = $"CDリリース {DateTimeOffset.Now:yyyyMMdd HHmm}";
        var metadataCandidates = await LookupDiscMetadataCandidatesAsync(selectedDrive);
        var defaultCandidate = metadataCandidates.FirstOrDefault(candidate => candidate.IsDefault);
        var discMetadata = defaultCandidate?.Metadata;
        var defaultWorkTitle = defaultCandidate?.Metadata.WorkTitle ?? defaultTitle;
        var defaultReleaseTitle = defaultCandidate?.Metadata.ReleaseTitle ?? defaultTitle;
        var defaultCreatorName = defaultCandidate?.Metadata.CreatorName ?? "不明なクリエイター";
        CoverArtImage? selectedCoverArt = null;
        var coverSelectionVersion = 0;

        var driveBox = new ComboBox
        {
            ItemsSource = drives,
            SelectedItem = selectedDrive,
            HorizontalAlignment = HorizontalAlignment.Stretch
        };
        var workTitleBox = new TextBox
        {
            Header = "ワーク",
            Text = defaultWorkTitle,
            PlaceholderText = "ワーク名"
        };
        var releaseTitleBox = new TextBox
        {
            Header = "リリース",
            Text = defaultReleaseTitle,
            PlaceholderText = "リリース名"
        };
        var creatorBox = new TextBox
        {
            Header = "クリエイター",
            Text = defaultCreatorName,
            PlaceholderText = "クリエイター、サークル、ナレーター、レーベル、出版社"
        };
        var metadataOptions = new ObservableCollection<MetadataOption>(CreateMetadataOptions(metadataCandidates));
        var initialCoverCandidates = await LookupCoverArtCandidatesAsync(discMetadata);
        var coverOptions = CreateCoverOptions(initialCoverCandidates);
        var metadataSearchBox = new TextBox
        {
            Header = "候補検索",
            PlaceholderText = "作品名、曲名、品番で検索"
        };
        var metadataSearchButton = new Button
        {
            Content = "検索",
            HorizontalAlignment = HorizontalAlignment.Left
        };
        var metadataSearchStatusText = new TextBlock
        {
            TextWrapping = TextWrapping.Wrap
        };
        var metadataBox = new ComboBox
        {
            Header = "メタデータ候補",
            ItemsSource = metadataOptions,
            SelectedItem = defaultCandidate is null
                ? metadataOptions[0]
                : metadataOptions.FirstOrDefault(option => ReferenceEquals(option.Metadata, defaultCandidate.Metadata)) ?? metadataOptions[0],
            HorizontalAlignment = HorizontalAlignment.Stretch
        };
        var coverBox = new ComboBox
        {
            Header = "カバー候補",
            ItemsSource = coverOptions,
            SelectedItem = SelectDefaultCoverOption(coverOptions),
            HorizontalAlignment = HorizontalAlignment.Stretch
        };

        metadataBox.SelectionChanged += (_, _) =>
        {
            if (metadataBox.SelectedItem is not MetadataOption option)
            {
                return;
            }

            discMetadata = option.Metadata;
            workTitleBox.Text = option.Metadata?.WorkTitle ?? defaultTitle;
            releaseTitleBox.Text = option.Metadata?.ReleaseTitle ?? defaultTitle;
            creatorBox.Text = option.Metadata?.CreatorName ?? "不明なクリエイター";
            selectedCoverArt = null;
            var selectionVersion = ++coverSelectionVersion;
            _ = RefreshCoverOptionsAsync(option.Metadata, coverBox, cover =>
            {
                if (selectionVersion == coverSelectionVersion)
                {
                    selectedCoverArt = cover;
                }
            });
        };

        coverBox.SelectionChanged += (_, _) =>
        {
            selectedCoverArt = coverBox.SelectedItem is CoverOption option ? option.Image : null;
        };
        selectedCoverArt = coverBox.SelectedItem is CoverOption initialCoverOption ? initialCoverOption.Image : null;

        metadataSearchButton.Click += async (_, _) =>
        {
            var keyword = metadataSearchBox.Text;
            if (string.IsNullOrWhiteSpace(keyword))
            {
                metadataSearchStatusText.Text = "検索キーワードを入力してください。";
                return;
            }

            metadataSearchButton.IsEnabled = false;
            metadataSearchStatusText.Text = "検索中";
            try
            {
                var searchDrive = driveBox.SelectedItem as CompactDiscDrive ?? selectedDrive;
                var externalCandidates = await SearchExternalMetadataCandidatesAsync(keyword, searchDrive);
                var added = AddMetadataOptions(metadataOptions, externalCandidates);
                metadataSearchStatusText.Text = added == 0
                    ? "新しい候補は見つかりませんでした。"
                    : $"{added} 件の候補を追加しました。";
            }
            finally
            {
                metadataSearchButton.IsEnabled = true;
            }
        };

        var form = new StackPanel { Spacing = 12 };
        form.Children.Add(new TextBlock
        {
            Text = "取り込み元ドライブと基本メタデータを指定します。候補は切り替えられます。",
            TextWrapping = TextWrapping.Wrap
        });
        form.Children.Add(driveBox);
        form.Children.Add(metadataBox);
        form.Children.Add(metadataSearchBox);
        form.Children.Add(metadataSearchButton);
        form.Children.Add(metadataSearchStatusText);
        form.Children.Add(coverBox);
        form.Children.Add(workTitleBox);
        form.Children.Add(releaseTitleBox);
        form.Children.Add(creatorBox);

        var dialog = new ContentDialog
        {
            XamlRoot = XamlRoot,
            Title = "オーディオCDを取り込む",
            Content = form,
            PrimaryButtonText = "取り込む",
            CloseButtonText = "キャンセル",
            DefaultButton = ContentDialogButton.Primary
        };

        var result = await dialog.ShowAsync();
        if (result != ContentDialogResult.Primary)
        {
            SetStatus("待機中");
            return;
        }

        if (driveBox.SelectedItem is CompactDiscDrive drive)
        {
            selectedDrive = drive;
            if (!ReferenceEquals(selectedDrive, drives[0]))
            {
                metadataCandidates = await LookupDiscMetadataCandidatesAsync(selectedDrive);
                discMetadata = metadataCandidates.FirstOrDefault(candidate => candidate.IsDefault)?.Metadata;
                var changedDriveCoverOptions = CreateCoverOptions(await LookupCoverArtCandidatesAsync(discMetadata));
                selectedCoverArt = SelectDefaultCoverOption(changedDriveCoverOptions).Image;
            }
        }

        var releaseId = Guid.NewGuid().ToString("n");
        var releaseDirectory = _libraryStore.CreateReleaseDirectory(releaseId);
        discMetadata = await ResolveSelectedMetadataDetailAsync(selectedDrive, discMetadata);
        var request = new CdRipRequest(
            selectedDrive,
            NormalizeRequired(workTitleBox.Text, defaultWorkTitle),
            NormalizeRequired(releaseTitleBox.Text, defaultReleaseTitle),
            NormalizeRequired(creatorBox.Text, defaultCreatorName),
            releaseDirectory,
            discMetadata);

        try
        {
            ShowImportJob(request.ReleaseTitle, "準備中", "CD取り込みを開始しています", 0);
            SetStatus("CD取り込みを開始中");

            var progress = new Progress<CdRipProgress>(ripProgress =>
            {
                UpdateImportJobProgress(ripProgress);
                SetStatus(ripProgress.Message);
            });

            var release = await Task.Run(() => _cdRippingService.RipAsync(request, progress).GetAwaiter().GetResult());
            await SaveCoverArtAsync(release, selectedCoverArt, releaseDirectory);
            _releases.Insert(0, release);
            await _libraryStore.SaveAsync(_releases);
            UpdateLibrarySummary();
            SelectRelease(release);
            SetStatus("CD取り込みが完了しました");
        }
        catch (Exception ex)
        {
            await ShowErrorAsync("CD取り込みに失敗しました", ex.Message);
            SetStatus("待機中");
        }
        finally
        {
            HideImportJob();
        }
    }

    private async Task SaveCoverArtAsync(LibraryRelease release, CoverArtImage? coverArt, string releaseDirectory)
    {
        if (coverArt is null)
        {
            return;
        }

        try
        {
            SetStatus("カバー画像を取得中");
            UpdateImportJobStep("カバー画像を取得中", "リリース画像を保存しています", 1);
            release.CoverAssetPath = await _coverArtService.DownloadPreferredAsync(coverArt, releaseDirectory);
        }
        catch
        {
            // Cover art is enrichment data; a missing or unavailable image should not fail the CD import.
        }
    }

    private void ShowImportJob(string releaseTitle, string trackText, string detailText, double percent)
    {
        ImportJobPanel.Visibility = Visibility.Visible;
        ImportJobTitleText.Text = "CDを取り込み中";
        ImportJobReleaseText.Text = releaseTitle;
        UpdateImportJobStep(trackText, detailText, percent);
    }

    private void HideImportJob()
    {
        ImportJobPanel.Visibility = Visibility.Collapsed;
        ImportJobProgressBar.Value = 0;
    }

    private void UpdateImportJobProgress(CdRipProgress progress)
    {
        var trackText = progress.TrackNumber is not null && progress.TrackCount is not null
            ? $"Track {progress.TrackNumber:00} / {progress.TrackCount}"
            : "処理中";
        var detailText = string.IsNullOrWhiteSpace(progress.TrackTitle)
            ? progress.Message
            : progress.TrackTitle;

        UpdateImportJobStep(trackText, detailText, progress.Percent);
    }

    private void UpdateImportJobStep(string trackText, string detailText, double percent)
    {
        if (ImportJobPanel.Visibility != Visibility.Visible)
        {
            return;
        }

        ImportJobTrackText.Text = trackText;
        ImportJobDetailText.Text = detailText;
        ImportJobProgressBar.Value = Math.Clamp(percent, 0, 1);
    }

    private async Task<IReadOnlyList<CoverArtCandidate>> LookupCoverArtCandidatesAsync(DiscMetadata? metadata)
    {
        if (metadata is null || string.IsNullOrWhiteSpace(metadata.SourceId))
        {
            return [];
        }

        try
        {
            SetStatus("カバー候補を取得中");
            return await _coverArtService.LookupCandidatesAsync(metadata.SourceId, metadata.ReleaseGroupId);
        }
        catch
        {
            return [];
        }
        finally
        {
            SetStatus("待機中");
        }
    }

    private async Task RefreshCoverOptionsAsync(
        DiscMetadata? metadata,
        ComboBox coverBox,
        Action<CoverArtImage?> onSelected)
    {
        coverBox.IsEnabled = false;
        var candidates = await LookupCoverArtCandidatesAsync(metadata);
        var options = CreateCoverOptions(candidates);
        coverBox.ItemsSource = options;
        coverBox.SelectedItem = SelectDefaultCoverOption(options);
        coverBox.IsEnabled = true;
        onSelected(coverBox.SelectedItem is CoverOption option ? option.Image : null);
    }

    private async Task<IReadOnlyList<DiscMetadataCandidate>> LookupDiscMetadataCandidatesAsync(CompactDiscDrive drive)
    {
        try
        {
            SetStatus("CDメタデータ候補を取得中");
            return await _discMetadataService.LookupCandidatesAsync(drive.TableOfContents);
        }
        catch
        {
            return [];
        }
        finally
        {
            SetStatus("待機中");
        }
    }

    private async Task<IReadOnlyList<DiscMetadataCandidate>> SearchExternalMetadataCandidatesAsync(
        string keyword,
        CompactDiscDrive drive)
    {
        try
        {
            SetStatus("外部メタデータ候補を検索中");
            return await _externalMetadataSearchService.SearchAsync(keyword, drive.TableOfContents);
        }
        catch
        {
            return [];
        }
        finally
        {
            SetStatus("待機中");
        }
    }

    private async Task<DiscMetadata?> ResolveSelectedMetadataDetailAsync(
        CompactDiscDrive drive,
        DiscMetadata? metadata)
    {
        if (metadata is not { Source: "MusicBrainz", Tracks.Count: 0 } ||
            string.IsNullOrWhiteSpace(metadata.SourceId))
        {
            return metadata;
        }

        try
        {
            SetStatus("選択したメタデータ候補の詳細を取得中");
            return await _discMetadataService.LookupReleaseAsync(metadata.SourceId, drive.TableOfContents) ?? metadata;
        }
        catch
        {
            return metadata;
        }
        finally
        {
            SetStatus("待機中");
        }
    }

    private void SelectRelease(LibraryRelease? release)
    {
        _selectedRelease = release;
        RecentReleasesView.SelectedItem = release;
        _leftTracks.Clear();
        _rightTracks.Clear();

        if (release is null)
        {
            SelectedReleaseTitleText.Text = "リリースがありません";
            SelectedCreatorText.Text = "CDを取り込んでライブラリを開始";
            SelectedMetadataText.Text = "音楽CD、朗読、ドラマCD、ASMR、オーディオブックを同じリリースとして扱います。";
            SelectedReleaseStatsText.Text = "リリースが選択されていません";
            PlayReleaseButton.IsEnabled = false;
            SelectedCoverImage.Source = null;
            return;
        }

        SelectedReleaseTitleText.Text = release.ReleaseTitle;
        SelectedCreatorText.Text = release.CreatorName;
        SelectedMetadataText.Text = release.MetadataLine;
        SelectedReleaseStatsText.Text = $"{release.TrackCount} トラック / {release.TotalDurationText}";
        PlayReleaseButton.IsEnabled = release.Tracks.Count > 0;
        SelectedCoverImage.Source = CreateBitmapImage(release.CoverAssetPath);

        var splitIndex = (int)Math.Ceiling(release.Tracks.Count / 2.0);
        foreach (var track in release.Tracks.Take(splitIndex))
        {
            _leftTracks.Add(track);
        }

        foreach (var track in release.Tracks.Skip(splitIndex))
        {
            _rightTracks.Add(track);
        }
    }

    private void PlayReleaseButton_Click(object sender, RoutedEventArgs e)
    {
        if (_selectedRelease is { Tracks.Count: > 0 } release)
        {
            PlayQueue(release.Tracks.ToList(), 0);
        }
    }

    private void ShuffleButton_Click(object sender, RoutedEventArgs e)
    {
        if (_selectedRelease is null || _selectedRelease.Tracks.Count == 0)
        {
            return;
        }

        var shuffled = _selectedRelease.Tracks.OrderBy(_ => Random.Shared.Next()).ToList();
        PlayQueue(shuffled, 0);
    }

    private void TrackPlayButton_Click(object sender, RoutedEventArgs e)
    {
        if (sender is Button { Tag: LibraryTrack track })
        {
            PlayTrack(track);
        }
    }

    private void TrackRow_DoubleTapped(object sender, DoubleTappedRoutedEventArgs e)
    {
        if (sender is FrameworkElement { DataContext: LibraryTrack track })
        {
            PlayTrack(track);
        }
    }

    private void PlayTrack(LibraryTrack track)
    {
        if (_selectedRelease is not null)
        {
            var selectedReleaseTracks = _selectedRelease.Tracks.ToList();
            var index = selectedReleaseTracks.FindIndex(candidate => candidate.Id == track.Id);
            if (index >= 0)
            {
                PlayQueue(selectedReleaseTracks, index);
                return;
            }
        }

        PlayQueue([track], 0);
    }

    private void PlayQueue(List<LibraryTrack> tracks, int startIndex)
    {
        if (tracks.Count == 0 || startIndex < 0 || startIndex >= tracks.Count)
        {
            return;
        }

        _playQueue = tracks;
        _playQueueIndex = startIndex;
        PlayCurrentQueueItem();
    }

    private void MediaPlayer_MediaEnded(MediaPlayer sender, object args)
    {
        DispatcherQueue.TryEnqueue(() =>
        {
            if (_playQueueIndex + 1 >= _playQueue.Count)
            {
                SetStatus("待機中");
                return;
            }

            _playQueueIndex++;
            PlayCurrentQueueItem();
        });
    }

    private void PlayCurrentQueueItem()
    {
        if (_playQueueIndex < 0 || _playQueueIndex >= _playQueue.Count)
        {
            return;
        }

        var track = _playQueue[_playQueueIndex];
        if (!File.Exists(track.AssetPath))
        {
            _ = ShowErrorAsync("トラックファイルが見つかりません", track.AssetPath);
            return;
        }

        PlayerElement.MediaPlayer.Source = MediaSource.CreateFromUri(new Uri(track.AssetPath));
        PlayerElement.MediaPlayer.Play();

        NowPlayingTitleText.Text = $"{track.TrackNumber:00}. {track.Title}";
        NowPlayingReleaseText.Text = _selectedRelease is null
            ? "ローカルライブラリ"
            : $"{_selectedRelease.ReleaseTitle} · {_selectedRelease.CreatorName}";
        SetStatus("再生中");
    }

    private void OpenLibraryFolder_Click(object sender, RoutedEventArgs e)
    {
        Directory.CreateDirectory(_libraryStore.RootPath);
        using var _ = System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo
        {
            FileName = _libraryStore.RootPath,
            UseShellExecute = true
        });
    }

    private void UpdateLibrarySummary()
    {
        var trackCount = _releases.Sum(release => release.Tracks.Count);
        LibrarySummaryText.Text = $"{_releases.Count} リリース · {trackCount} トラック";
    }

    private void SetStatus(string text)
    {
        StatusText.Text = text;
    }

    private static BitmapImage? CreateBitmapImage(string? path)
    {
        return string.IsNullOrWhiteSpace(path) || !File.Exists(path)
            ? null
            : new BitmapImage(new Uri(path));
    }

    private async Task ShowMessageAsync(string title, string message)
    {
        var dialog = new ContentDialog
        {
            XamlRoot = XamlRoot,
            Title = title,
            Content = message,
            CloseButtonText = "OK"
        };

        await dialog.ShowAsync();
    }

    private async Task ShowErrorAsync(string title, string message)
    {
        await ShowMessageAsync(title, message);
    }

    private static string NormalizeRequired(string value, string fallback)
    {
        return string.IsNullOrWhiteSpace(value) ? fallback : value.Trim();
    }

    private static List<MetadataOption> CreateMetadataOptions(IReadOnlyList<DiscMetadataCandidate> candidates)
    {
        var options = new List<MetadataOption>
        {
            new("手入力（候補を使わない）", null)
        };

        options.AddRange(candidates.Select(candidate => new MetadataOption(candidate.ToString(), candidate.Metadata)));
        return options;
    }

    private static int AddMetadataOptions(
        ObservableCollection<MetadataOption> options,
        IReadOnlyList<DiscMetadataCandidate> candidates)
    {
        var added = 0;
        foreach (var candidate in candidates)
        {
            if (options.Any(option => option.Metadata is not null &&
                string.Equals(option.Metadata.Source, candidate.Metadata.Source, StringComparison.OrdinalIgnoreCase) &&
                string.Equals(option.Metadata.SourceId, candidate.Metadata.SourceId, StringComparison.OrdinalIgnoreCase)))
            {
                continue;
            }

            options.Add(new MetadataOption(candidate.ToString(), candidate.Metadata));
            added++;
        }

        return added;
    }

    private sealed record MetadataOption(string Label, DiscMetadata? Metadata)
    {
        public override string ToString() => Label;
    }

    private static List<CoverOption> CreateCoverOptions(IReadOnlyList<CoverArtCandidate> candidates)
    {
        var options = new List<CoverOption>
        {
            new("カバーなし", null, IsDefault: candidates.Count == 0)
        };

        options.AddRange(candidates.Select(candidate => new CoverOption(
            candidate.ToString(),
            candidate.Image,
            candidate.IsDefault)));
        return options;
    }

    private static CoverOption SelectDefaultCoverOption(IReadOnlyList<CoverOption> options)
    {
        return options.FirstOrDefault(option => option.IsDefault) ?? options[0];
    }

    private sealed record CoverOption(string Label, CoverArtImage? Image, bool IsDefault)
    {
        public override string ToString() => Label;
    }
}
