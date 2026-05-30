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
        var discMetadata = await LookupDiscMetadataAsync(selectedDrive);
        var defaultWorkTitle = discMetadata?.WorkTitle ?? defaultTitle;
        var defaultReleaseTitle = discMetadata?.ReleaseTitle ?? defaultTitle;
        var defaultCreatorName = discMetadata?.CreatorName ?? "不明なクリエイター";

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

        var form = new StackPanel { Spacing = 12 };
        form.Children.Add(new TextBlock
        {
            Text = "取り込み元ドライブと基本メタデータを指定します。トラック名は後から編集できます。",
            TextWrapping = TextWrapping.Wrap
        });
        form.Children.Add(driveBox);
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
                discMetadata = await LookupDiscMetadataAsync(selectedDrive);
            }
        }

        var releaseId = Guid.NewGuid().ToString("n");
        var releaseDirectory = _libraryStore.CreateReleaseDirectory(releaseId);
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
            await SaveCoverArtAsync(release, discMetadata, releaseDirectory);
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

    private async Task SaveCoverArtAsync(LibraryRelease release, DiscMetadata? metadata, string releaseDirectory)
    {
        if (metadata is null || string.IsNullOrWhiteSpace(metadata.SourceId))
        {
            return;
        }

        try
        {
            SetStatus("カバー画像を取得中");
            UpdateImportJobStep("カバー画像を取得中", "リリース画像を保存しています", 1);
            var coverArt = await _coverArtService.LookupAsync(metadata.SourceId, metadata.ReleaseGroupId);
            if (coverArt is null)
            {
                return;
            }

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

    private async Task<DiscMetadata?> LookupDiscMetadataAsync(CompactDiscDrive drive)
    {
        try
        {
            SetStatus("CDメタデータを取得中");
            return await _discMetadataService.LookupAsync(drive.TableOfContents);
        }
        catch
        {
            return null;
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
}
