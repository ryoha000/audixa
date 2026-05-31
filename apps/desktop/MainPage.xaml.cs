using System.Collections.ObjectModel;
using System.Globalization;
using System.Numerics;
using System.Text;
using Audixa.Desktop.Models;
using Audixa.Desktop.Services;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Controls.Primitives;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Markup;
using Microsoft.UI.Xaml.Media.Imaging;
using Windows.Media.Core;
using Windows.Media.Playback;
using Windows.Storage.Pickers;
using Windows.System;

namespace Audixa.Desktop;

public sealed partial class MainPage : Page
{
    private readonly LibraryStore _libraryStore = new();
    private readonly CdRippingService _cdRippingService = new();
    private readonly MusicBrainzDiscMetadataService _discMetadataService = new();
    private readonly ExternalMetadataSearchService _externalMetadataSearchService = new();
    private readonly CoverArtArchiveService _coverArtService = new();
    private readonly ObservableCollection<LibraryRelease> _releases = [];
    private readonly ObservableCollection<LibraryRelease> _visibleReleases = [];
    private readonly ObservableCollection<LibraryTrack> _leftTracks = [];
    private readonly ObservableCollection<LibraryTrack> _rightTracks = [];

    private LibraryRelease? _selectedRelease;
    private LibraryRelease? _nowPlayingRelease;
    private LibraryTrack? _nowPlayingTrack;
    private List<LibraryTrack> _playQueue = [];
    private int _playQueueIndex = -1;
    private bool _isSeekingPlayback;
    private bool _isUpdatingPlaybackUi;
    private int _playbackPersistenceTicks;
    private bool _isImportCdFlowActive;
    private bool _isReleasePaneOpen = true;
    private PendingDeletedRelease? _pendingDeletedRelease;
    private Microsoft.UI.Dispatching.DispatcherQueueTimer? _deleteUndoTimer;
    private Microsoft.UI.Dispatching.DispatcherQueueTimer? _playbackProgressTimer;
    private CancellationTokenSource? _activeImportCancellation;
    private CdRipControl? _activeImportControl;

    private static readonly IReadOnlyList<WorkKindOption> WorkKindOptions =
    [
        new("music", "Music"),
        new("spoken_word", "Spoken word"),
        new("drama", "Drama"),
        new("asmr", "ASMR"),
        new("audiobook", "Audiobook"),
        new("sound_effect", "Sound effect"),
        new("other", "Other")
    ];

    private static readonly IReadOnlyList<CreatorRoleOption> CreatorRoleOptions =
    [
        new("author", "Author"),
        new("circle", "Circle"),
        new("label", "Label"),
        new("narrator", "Narrator"),
        new("voice_actor", "Voice actor"),
        new("composer", "Composer"),
        new("performer", "Performer"),
        new("producer", "Producer"),
        new("publisher", "Publisher"),
        new("other", "Other")
    ];

    public MainPage()
    {
        InitializeComponent();

        var mediaPlayer = new MediaPlayer();
        mediaPlayer.MediaEnded += MediaPlayer_MediaEnded;
        PlayerElement.SetMediaPlayer(mediaPlayer);

        RecentReleasesView.ItemsSource = _visibleReleases;
        LeftTrackList.ItemsSource = _leftTracks;
        RightTrackList.ItemsSource = _rightTracks;
        SmartCollectionComboBox.SelectedIndex = 0;
        SortComboBox.SelectedIndex = 0;
        _playbackProgressTimer = DispatcherQueue.CreateTimer();
        _playbackProgressTimer.Interval = TimeSpan.FromSeconds(1);
        _playbackProgressTimer.Tick += PlaybackProgressTimer_Tick;
        _playbackProgressTimer.Start();
        SetReleasePaneOpen(isOpen: true);
        UpdatePlaybackUi();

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

        ApplyLibraryFilters(selectFirstIfNeeded: true);
        UpdateLibrarySummary();
        SetStatus("待機中");
    }

    private void RecentReleasesView_ItemClick(object sender, ItemClickEventArgs e)
    {
        if (e.ClickedItem is LibraryRelease release)
        {
            SelectRelease(release);
        }
    }

    private void CloseReleasePaneButton_Click(object sender, RoutedEventArgs e)
    {
        SetReleasePaneOpen(isOpen: false);
    }

    private void SetReleasePaneOpen(bool isOpen)
    {
        _isReleasePaneOpen = isOpen;
        SelectedReleasePane.Visibility = isOpen ? Visibility.Visible : Visibility.Collapsed;
    }

    private async void DeleteReleaseMenuItem_Click(object sender, RoutedEventArgs e)
    {
        if (sender is MenuFlyoutItem { Tag: LibraryRelease release })
        {
            await ConfirmDeleteReleaseAsync(release);
        }
    }

    private async void RipButton_Click(object sender, RoutedEventArgs e)
    {
        if (_isImportCdFlowActive)
        {
            SetStatus("CD取り込みの準備中です");
            return;
        }

        _isImportCdFlowActive = true;
        if (sender is Control control)
        {
            control.IsEnabled = false;
        }

        try
        {
            await ImportCdAsync();
        }
        finally
        {
            if (sender is Control clickedControl)
            {
                clickedControl.IsEnabled = true;
            }

            _isImportCdFlowActive = false;
        }
    }

    private async void ImportFilesButton_Click(object sender, RoutedEventArgs e)
    {
        if (sender is Control control)
        {
            control.IsEnabled = false;
        }

        try
        {
            await ImportLocalFilesAsync();
        }
        finally
        {
            if (sender is Control clickedControl)
            {
                clickedControl.IsEnabled = true;
            }
        }
    }

    private async Task ImportLocalFilesAsync()
    {
        var choiceDialog = new ContentDialog
        {
            XamlRoot = XamlRoot,
            Title = "ローカル音声を取り込む",
            Content = "フォルダまたはZIPから、音声と同梱Assetをリリースとして取り込みます。",
            PrimaryButtonText = "フォルダ",
            SecondaryButtonText = "ZIP",
            CloseButtonText = "キャンセル",
            DefaultButton = ContentDialogButton.Primary
        };
        var choice = await choiceDialog.ShowAsync();
        if (choice == ContentDialogResult.None)
        {
            return;
        }

        string sourcePath;
        string sourceName;
        string? tempExtractPath = null;
        if (choice == ContentDialogResult.Primary)
        {
            var picker = new FolderPicker();
            picker.FileTypeFilter.Add("*");
            InitializePicker(picker);
            var folder = await picker.PickSingleFolderAsync();
            if (folder is null)
            {
                return;
            }

            sourcePath = folder.Path;
            sourceName = folder.Name;
        }
        else
        {
            var picker = new FileOpenPicker();
            picker.FileTypeFilter.Add(".zip");
            InitializePicker(picker);
            var file = await picker.PickSingleFileAsync();
            if (file is null)
            {
                return;
            }

            tempExtractPath = Path.Combine(Path.GetTempPath(), "Audixa", "zip-import", Guid.NewGuid().ToString("n"));
            Directory.CreateDirectory(tempExtractPath);
            System.IO.Compression.ZipFile.ExtractToDirectory(file.Path, tempExtractPath);
            sourcePath = tempExtractPath;
            sourceName = Path.GetFileNameWithoutExtension(file.Name);
        }

        try
        {
            var imported = await CreateReleaseFromLocalPathAsync(sourcePath, sourceName);
            _releases.Insert(0, imported);
            await _libraryStore.SaveAsync(_releases);
            ApplyLibraryFilters(selectFirstIfNeeded: false);
            UpdateLibrarySummary();
            SelectRelease(imported);
            SetStatus("ローカル音声を取り込みました");
        }
        catch (Exception ex)
        {
            await ShowErrorAsync("ローカル音声を取り込めませんでした", ex.Message);
        }
        finally
        {
            if (tempExtractPath is not null && Directory.Exists(tempExtractPath))
            {
                Directory.Delete(tempExtractPath, recursive: true);
            }
        }
    }

    private async Task<LibraryRelease> CreateReleaseFromLocalPathAsync(string sourcePath, string sourceName)
    {
        var files = Directory.EnumerateFiles(sourcePath, "*", SearchOption.AllDirectories)
            .OrderBy(path => path, StringComparer.CurrentCultureIgnoreCase)
            .ToList();
        var audioFiles = files.Where(IsImportableAudioFile).ToList();
        if (audioFiles.Count == 0)
        {
            throw new InvalidOperationException("取り込み可能な音声ファイルが見つかりませんでした。");
        }

        var releaseId = Guid.NewGuid().ToString("n");
        var releaseDirectory = _libraryStore.CreateReleaseDirectory(releaseId);
        var release = new LibraryRelease
        {
            Id = releaseId,
            WorkTitle = sourceName,
            WorkKind = "other",
            ReleaseTitle = sourceName,
            CreatorName = "Unknown creator",
            Creators = [new LibraryCreator { Name = "Unknown creator", Roles = ["other"] }],
            ReleaseKind = "file_import",
            ImportedAt = DateTimeOffset.Now,
            Tracks = []
        };

        var trackIndex = 1;
        foreach (var audioFile in audioFiles)
        {
            var destination = CopyImportAsset(audioFile, releaseDirectory, "audio", trackIndex);
            release.Tracks.Add(new LibraryTrack
            {
                DiscNumber = 1,
                TrackNumber = trackIndex,
                Title = Path.GetFileNameWithoutExtension(audioFile),
                CreatorName = release.CreatorName,
                DurationSeconds = 0,
                AssetPath = destination
            });
            trackIndex++;
        }

        var extraIndex = 1;
        foreach (var assetFile in files.Except(audioFiles, StringComparer.OrdinalIgnoreCase).Where(IsImportableCompanionAsset))
        {
            var kind = GetCompanionAssetKind(assetFile);
            var destination = CopyImportAsset(assetFile, releaseDirectory, kind, extraIndex);
            var asset = await ContractCatalogExporter.CreateAssetAsync(release, destination, kind, extraIndex);
            release.Assets.Add(asset);
            if (kind == "cover_image" && string.IsNullOrWhiteSpace(release.CoverAssetPath))
            {
                release.CoverAssetPath = destination;
            }

            extraIndex++;
        }

        return release;
    }

    private static string CopyImportAsset(string sourcePath, string releaseDirectory, string kind, int index)
    {
        var kindDirectory = Path.Combine(releaseDirectory, kind);
        Directory.CreateDirectory(kindDirectory);
        var destination = Path.Combine(kindDirectory, $"{index:000}-{SanitizeLocalFileName(Path.GetFileName(sourcePath))}");
        File.Copy(sourcePath, destination, overwrite: true);
        return destination;
    }

    private static bool IsImportableAudioFile(string path)
    {
        return Path.GetExtension(path).ToLowerInvariant() is ".wav" or ".flac" or ".opus" or ".ogg" or ".mp3" or ".m4a";
    }

    private static bool IsImportableCompanionAsset(string path)
    {
        return Path.GetExtension(path).ToLowerInvariant() is ".jpg" or ".jpeg" or ".png" or ".webp" or ".pdf" or ".cue" or ".lrc" or ".txt" or ".json";
    }

    private static string GetCompanionAssetKind(string path)
    {
        var fileName = Path.GetFileName(path).ToLowerInvariant();
        return Path.GetExtension(path).ToLowerInvariant() switch
        {
            ".jpg" or ".jpeg" or ".png" or ".webp" => "cover_image",
            ".pdf" => "booklet",
            ".cue" => "cue_sheet",
            ".lrc" or ".txt" when fileName.Contains("lyric", StringComparison.Ordinal) || fileName.Contains("歌詞", StringComparison.Ordinal) => "metadata",
            ".txt" when fileName.Contains("script", StringComparison.Ordinal) || fileName.Contains("台本", StringComparison.Ordinal) => "metadata",
            _ => "metadata"
        };
    }

    private static string SanitizeLocalFileName(string value)
    {
        foreach (var invalid in Path.GetInvalidFileNameChars())
        {
            value = value.Replace(invalid, '_');
        }

        return value;
    }

    private static void InitializePicker(object picker)
    {
        if (App.MainWindow is null)
        {
            return;
        }

        WinRT.Interop.InitializeWithWindow.Initialize(
            picker,
            WinRT.Interop.WindowNative.GetWindowHandle(App.MainWindow));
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
        IReadOnlyList<DiscMetadataCandidate> metadataCandidates = [];
        var metadataOptions = new ObservableCollection<MetadataOption>(CreateMetadataOptions(metadataCandidates));
        var selectedMetadataOption = SelectDefaultMetadataOption(metadataOptions);
        var discMetadata = selectedMetadataOption.Metadata;
        var defaultWorkTitle = defaultTitle;
        var defaultReleaseTitle = defaultTitle;
        var defaultCreatorName = "不明なクリエイター";
        var defaultWorkKind = InferWorkKind(discMetadata);
        var defaultCreatorRole = InferCreatorRole(discMetadata);
        var defaultTags = InferTags(discMetadata);
        CoverArtImage? selectedCoverArt = null;
        var coverSelectionVersion = 0;
        var dialogIsOpen = false;
        var suppressFieldEditTracking = false;
        var userEditedFields = false;
        var suppressMetadataSelectionChanged = false;
        var trackPreviews = new ObservableCollection<ImportTrackPreview>(CreateImportTrackPreviews(selectedDrive, discMetadata));

        var driveBox = new ComboBox
        {
            ItemsSource = drives,
            SelectedItem = selectedDrive,
            Header = "取り込み元ドライブ",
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
        var workKindBox = new ComboBox
        {
            Header = "Work kind",
            ItemsSource = WorkKindOptions,
            SelectedItem = FindWorkKindOption(defaultWorkKind),
            HorizontalAlignment = HorizontalAlignment.Stretch
        };
        var creatorRoleBox = new ComboBox
        {
            Header = "Creator role",
            ItemsSource = CreatorRoleOptions,
            SelectedItem = FindCreatorRoleOption(defaultCreatorRole),
            HorizontalAlignment = HorizontalAlignment.Stretch
        };
        var tagsBox = new TextBox
        {
            Header = "Tags",
            Text = string.Join(", ", defaultTags),
            PlaceholderText = "例: spoken-word, cd-import"
        };
        var coverOptions = CreateCoverOptions([]);
        var metadataSearchBox = new TextBox
        {
            PlaceholderText = "作品名、曲名、品番で検索"
        };
        var metadataSearchButton = new Button
        {
            Content = "検索",
            MinWidth = 88
        };
        var metadataSearchProgress = new ProgressBar
        {
            Height = 3,
            IsIndeterminate = true,
            Visibility = Visibility.Collapsed
        };
        var metadataSearchStatusText = new TextBlock
        {
            FontSize = 12,
            Text = "Disc IDの候補を読み込み中",
            TextWrapping = TextWrapping.Wrap
        };
        var metadataList = new ListView
        {
            Header = "メタデータ候補",
            ItemsSource = metadataOptions,
            SelectedItem = selectedMetadataOption,
            ItemTemplate = CreateMetadataOptionTemplate(),
            SelectionMode = ListViewSelectionMode.Single,
            HorizontalAlignment = HorizontalAlignment.Stretch,
            VerticalAlignment = VerticalAlignment.Stretch
        };
        var coverBox = new ComboBox
        {
            Header = "カバー候補",
            ItemsSource = coverOptions,
            SelectedItem = SelectDefaultCoverOption(coverOptions),
            HorizontalAlignment = HorizontalAlignment.Stretch
        };
        var coverPreviewImage = new Image
        {
            Stretch = Microsoft.UI.Xaml.Media.Stretch.UniformToFill
        };
        var coverPreviewStatusText = new TextBlock
        {
            FontSize = 12,
            Text = "カバーなし",
            TextWrapping = TextWrapping.Wrap
        };
        var importPreviewStarted = false;
        var importPreviewVersion = 0;
        CancellationTokenSource? importPreviewCancellation = null;
        var importPlaybackStatusText = new TextBlock
        {
            FontSize = 12,
            Text = "トラックを選択するとCDからプレビューを作成して再生します。",
            TextWrapping = TextWrapping.Wrap
        };
        var previewStopButton = new Button
        {
            IsEnabled = false,
            MinWidth = 88,
            Padding = new Thickness(10, 5, 10, 5)
        };
        ToolTipService.SetToolTip(previewStopButton, "プレビューを停止");
        var previewStopContent = new StackPanel
        {
            Orientation = Orientation.Horizontal,
            Spacing = 8
        };
        previewStopContent.Children.Add(new FontIcon
        {
            FontSize = 13,
            Glyph = "\uE71A"
        });
        previewStopContent.Children.Add(new TextBlock
        {
            Text = "停止"
        });
        previewStopButton.Content = previewStopContent;
        var trackPreviewList = new ListView
        {
            Header = "トラック",
            ItemsSource = trackPreviews,
            ItemTemplate = CreateImportTrackTemplate(),
            IsItemClickEnabled = true,
            SelectionMode = ListViewSelectionMode.Single,
            VerticalAlignment = VerticalAlignment.Stretch
        };

        void UpdateCoverPreview(CoverArtImage? coverArt)
        {
            coverPreviewImage.Source = coverArt is null
                ? null
                : new BitmapImage(coverArt.PreferredDisplayUri);
            coverPreviewStatusText.Text = coverArt is null
                ? "カバーなし"
                : $"{string.Join(", ", coverArt.Types.DefaultIfEmpty("画像"))} · {coverArt.PreferredDisplayUri.Host}";
        }

        void UpdateTrackPreviews(CompactDiscDrive drive, DiscMetadata? metadata)
        {
            trackPreviews.Clear();
            foreach (var track in CreateImportTrackPreviews(drive, metadata))
            {
                trackPreviews.Add(track);
            }
        }

        async Task ApplyMetadataOptionAsync(MetadataOption option, bool updateFields = true)
        {
            discMetadata = option.Metadata;
            defaultWorkTitle = option.Metadata?.WorkTitle ?? defaultTitle;
            defaultReleaseTitle = option.Metadata?.ReleaseTitle ?? defaultTitle;
            defaultCreatorName = option.Metadata?.CreatorName ?? "不明なクリエイター";
            defaultWorkKind = InferWorkKind(option.Metadata);
            defaultCreatorRole = InferCreatorRole(option.Metadata);
            defaultTags = InferTags(option.Metadata);
            if (updateFields)
            {
                try
                {
                    suppressFieldEditTracking = true;
                    workTitleBox.Text = defaultWorkTitle;
                    releaseTitleBox.Text = defaultReleaseTitle;
                    creatorBox.Text = defaultCreatorName;
                    workKindBox.SelectedItem = FindWorkKindOption(defaultWorkKind);
                    creatorRoleBox.SelectedItem = FindCreatorRoleOption(defaultCreatorRole);
                    tagsBox.Text = string.Join(", ", defaultTags);
                }
                finally
                {
                    suppressFieldEditTracking = false;
                }
            }

            UpdateTrackPreviews(selectedDrive, option.Metadata);

            selectedCoverArt = null;
            UpdateCoverPreview(null);
            var selectionVersion = ++coverSelectionVersion;
            coverPreviewStatusText.Text = "カバー候補を取得中";
            await RefreshCoverOptionsAsync(option.Metadata, coverBox, cover =>
            {
                if (dialogIsOpen && selectionVersion == coverSelectionVersion)
                {
                    selectedCoverArt = cover;
                    UpdateCoverPreview(cover);
                }
            }, () => dialogIsOpen);
        }

        void StopImportTrackPreview(string statusText)
        {
            importPreviewVersion++;
            importPreviewCancellation?.Cancel();
            importPreviewCancellation?.Dispose();
            importPreviewCancellation = null;

            PlayerElement.MediaPlayer.Pause();
            PlayerElement.MediaPlayer.Source = null;
            importPreviewStarted = false;
            previewStopButton.IsEnabled = false;
            trackPreviewList.SelectedItem = null;
            importPlaybackStatusText.Text = statusText;
            NowPlayingTitleText.Text = "停止中";
            NowPlayingReleaseText.Text = "リリースまたはトラックを選択";
            NowPlayingCoverImage.Source = null;
            UpdatePlaybackUi();
            SetStatus("待機中");
        }

        async Task PlayImportTrackPreviewAsync(ImportTrackPreview track)
        {
            importPreviewVersion++;
            importPreviewCancellation?.Cancel();
            importPreviewCancellation?.Dispose();
            importPreviewCancellation = new CancellationTokenSource();
            var cancellationToken = importPreviewCancellation.Token;
            var previewVersion = importPreviewVersion;
            previewStopButton.IsEnabled = true;
            importPreviewStarted = true;

            try
            {
                var drive = driveBox.SelectedItem as CompactDiscDrive ?? selectedDrive;
                importPlaybackStatusText.Text = $"Track {track.TrackNumber:00} を準備中";
                SetStatus("CDトラックのプレビューを準備中");

                var progress = new Progress<CdRipProgress>(previewProgress =>
                {
                    var percent = Math.Clamp(previewProgress.Percent, 0, 1);
                    importPlaybackStatusText.Text = $"{previewProgress.Message} · {percent:P0}";
                });
                var previewDirectory = Path.Combine(
                    Path.GetTempPath(),
                    "Audixa",
                    "cd-preview",
                    drive.TableOfContents.DiscId);
                var previewPath = await _cdRippingService.ExtractPreviewTrackAsync(
                    drive,
                    track.TrackNumber,
                    previewDirectory,
                    progress,
                    cancellationToken);

                if (cancellationToken.IsCancellationRequested ||
                    previewVersion != importPreviewVersion ||
                    !dialogIsOpen)
                {
                    return;
                }

                PlayerElement.MediaPlayer.Source = MediaSource.CreateFromUri(new Uri(previewPath));
                PlayerElement.MediaPlayer.Play();
                NowPlayingTitleText.Text = $"{track.TrackNumber:00}. {track.Title}";
                NowPlayingReleaseText.Text = "CDプレビュー";
                NowPlayingCoverImage.Source = null;
                UpdatePlaybackUi();
                importPlaybackStatusText.Text = $"再生中: {track.TrackNumber:00}. {track.Title}";
                SetStatus("CDトラックをプレビュー再生中");
            }
            catch (OperationCanceledException)
            {
                if (previewVersion == importPreviewVersion)
                {
                    importPlaybackStatusText.Text = "プレビューを停止しました。";
                    previewStopButton.IsEnabled = false;
                }
            }
            catch (Exception ex)
            {
                importPlaybackStatusText.Text = "プレビュー再生に失敗しました。";
                previewStopButton.IsEnabled = false;
                importPreviewStarted = false;
                await ShowErrorAsync("トラックを再生できませんでした", ex.Message);
                SetStatus("待機中");
            }
        }

        workTitleBox.TextChanged += (_, _) =>
        {
            if (!suppressFieldEditTracking)
            {
                userEditedFields = true;
            }
        };
        releaseTitleBox.TextChanged += (_, _) =>
        {
            if (!suppressFieldEditTracking)
            {
                userEditedFields = true;
            }
        };
        creatorBox.TextChanged += (_, _) =>
        {
            if (!suppressFieldEditTracking)
            {
                userEditedFields = true;
            }
        };
        workKindBox.SelectionChanged += (_, _) =>
        {
            if (!suppressFieldEditTracking)
            {
                userEditedFields = true;
            }
        };
        creatorRoleBox.SelectionChanged += (_, _) =>
        {
            if (!suppressFieldEditTracking)
            {
                userEditedFields = true;
            }
        };
        tagsBox.TextChanged += (_, _) =>
        {
            if (!suppressFieldEditTracking)
            {
                userEditedFields = true;
            }
        };

        trackPreviewList.SelectionChanged += async (_, _) =>
        {
            if (trackPreviewList.SelectedItem is ImportTrackPreview track)
            {
                await PlayImportTrackPreviewAsync(track);
            }
        };

        metadataList.SelectionChanged += async (_, _) =>
        {
            if (suppressMetadataSelectionChanged)
            {
                return;
            }

            if (metadataList.SelectedItem is not MetadataOption option)
            {
                return;
            }

            await ApplyMetadataOptionAsync(option);
        };

        coverBox.SelectionChanged += (_, _) =>
        {
            selectedCoverArt = coverBox.SelectedItem is CoverOption option ? option.Image : null;
            UpdateCoverPreview(selectedCoverArt);
        };
        previewStopButton.Click += (_, _) =>
        {
            StopImportTrackPreview("プレビューを停止しました。");
        };
        selectedCoverArt = coverBox.SelectedItem is CoverOption initialCoverOption ? initialCoverOption.Image : null;
        UpdateCoverPreview(selectedCoverArt);

        driveBox.SelectionChanged += async (_, _) =>
        {
            if (driveBox.SelectedItem is not CompactDiscDrive drive ||
                ReferenceEquals(drive, selectedDrive))
            {
                return;
            }

            selectedDrive = drive;
            defaultTitle = $"CDリリース {DateTimeOffset.Now:yyyyMMdd HHmm}";
            userEditedFields = false;
            metadataList.IsEnabled = false;
            metadataSearchButton.IsEnabled = false;
            metadataSearchStatusText.Text = "選択したドライブのメタデータ候補を取得中";
            metadataCandidates = await LookupDiscMetadataCandidatesAsync(selectedDrive);
            if (!dialogIsOpen)
            {
                return;
            }

            metadataOptions.Clear();
            foreach (var option in CreateMetadataOptions(metadataCandidates))
            {
                metadataOptions.Add(option);
            }

            var optionToApply = SelectDefaultMetadataOption(metadataOptions);
            try
            {
                suppressMetadataSelectionChanged = true;
                metadataList.SelectedItem = optionToApply;
            }
            finally
            {
                suppressMetadataSelectionChanged = false;
            }

            metadataList.ScrollIntoView(optionToApply);
            await ApplyMetadataOptionAsync(optionToApply);
            if (!dialogIsOpen)
            {
                return;
            }

            metadataSearchButton.IsEnabled = true;
            metadataList.IsEnabled = true;
            metadataSearchStatusText.Text = metadataCandidates.Count == 0
                ? "このDisc IDの候補は見つかりませんでした。検索で追加できます。"
                : $"{metadataCandidates.Count} 件の候補を読み込みました。";
        };

        async Task LoadInitialMetadataAsync()
        {
            metadataList.IsEnabled = false;
            metadataSearchButton.IsEnabled = false;
            metadataSearchProgress.Visibility = Visibility.Visible;
            metadataSearchStatusText.Text = "Disc IDの候補を読み込み中";

            try
            {
                metadataCandidates = await LookupDiscMetadataCandidatesAsync(selectedDrive);
                if (!dialogIsOpen)
                {
                    return;
                }

                metadataOptions.Clear();
                foreach (var option in CreateMetadataOptions(metadataCandidates))
                {
                    metadataOptions.Add(option);
                }

                var optionToApply = SelectDefaultMetadataOption(metadataOptions);
                try
                {
                    suppressMetadataSelectionChanged = true;
                    metadataList.SelectedItem = optionToApply;
                }
                finally
                {
                    suppressMetadataSelectionChanged = false;
                }

                metadataList.ScrollIntoView(optionToApply);
                await ApplyMetadataOptionAsync(optionToApply, updateFields: !userEditedFields);
                if (!dialogIsOpen)
                {
                    return;
                }

                metadataSearchStatusText.Text = metadataCandidates.Count == 0
                    ? "このDisc IDの候補は見つかりませんでした。検索で追加できます。"
                    : $"{metadataCandidates.Count} 件の候補を読み込みました。";
            }
            finally
            {
                suppressMetadataSelectionChanged = false;
                if (dialogIsOpen)
                {
                    metadataSearchProgress.Visibility = Visibility.Collapsed;
                    metadataSearchButton.IsEnabled = true;
                    metadataList.IsEnabled = true;
                }
            }
        }

        var searchInProgress = false;
        async Task SearchMetadataAsync()
        {
            if (searchInProgress)
            {
                return;
            }

            var keyword = metadataSearchBox.Text;
            if (string.IsNullOrWhiteSpace(keyword))
            {
                metadataSearchStatusText.Text = "検索キーワードを入力してください。";
                return;
            }

            searchInProgress = true;
            metadataSearchButton.IsEnabled = false;
            metadataSearchProgress.Visibility = Visibility.Visible;
            var startedAt = DateTimeOffset.Now;
            var searchActive = true;
            var timer = DispatcherQueue.CreateTimer();
            timer.Interval = TimeSpan.FromSeconds(1);
            timer.Tick += (_, _) =>
            {
                if (!searchActive)
                {
                    return;
                }

                var elapsed = (int)(DateTimeOffset.Now - startedAt).TotalSeconds;
                metadataSearchStatusText.Text = $"検索中 · {elapsed}秒経過";
            };
            timer.Start();
            metadataSearchStatusText.Text = "検索中";
            try
            {
                var searchDrive = driveBox.SelectedItem as CompactDiscDrive ?? selectedDrive;
                var progress = new Progress<string>(phase =>
                {
                    if (!searchActive)
                    {
                        return;
                    }

                    var elapsed = (int)(DateTimeOffset.Now - startedAt).TotalSeconds;
                    metadataSearchStatusText.Text = $"{phase} · {elapsed}秒経過";
                });
                var externalCandidates = await SearchExternalMetadataCandidatesAsync(keyword, searchDrive, progress);
                searchActive = false;
                var addedOptions = AddMetadataOptions(metadataOptions, externalCandidates);
                if (addedOptions.Count > 0)
                {
                    var bestAdded = addedOptions[0];
                    metadataList.SelectedItem = bestAdded;
                    metadataList.ScrollIntoView(bestAdded);
                }

                metadataSearchStatusText.Text = addedOptions.Count == 0
                    ? "新しい候補は見つかりませんでした。"
                    : $"{addedOptions.Count} 件の候補を追加し、最上位候補を適用しました。";
            }
            catch (Exception ex)
            {
                metadataSearchStatusText.Text = $"検索に失敗しました: {ex.Message}";
            }
            finally
            {
                searchActive = false;
                searchInProgress = false;
                timer.Stop();
                metadataSearchProgress.Visibility = Visibility.Collapsed;
                metadataSearchButton.IsEnabled = true;
            }
        }

        metadataSearchBox.KeyDown += async (_, args) =>
        {
            if (args.Key != Windows.System.VirtualKey.Enter)
            {
                return;
            }

            args.Handled = true;
            await SearchMetadataAsync();
        };

        metadataSearchButton.Click += async (_, _) =>
        {
            await SearchMetadataAsync();
        };

        var availableWidth = ActualWidth > 0 ? ActualWidth : 1280;
        var availableHeight = ActualHeight > 0 ? ActualHeight : 720;
        var dialogWidth = Math.Min(Math.Max(availableWidth - 96, 760), 1240);
        var dialogHeight = Math.Min(Math.Max(availableHeight - 72, 540), 900);
        var contentWidth = Math.Max(672, dialogWidth - 48);
        var contentHeight = Math.Max(420, dialogHeight - 132);
        var form = new Grid
        {
            Width = contentWidth,
            Height = contentHeight,
            RowSpacing = 14
        };
        form.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        form.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });

        var topGrid = new Grid { ColumnSpacing = 10 };
        topGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(300) });
        topGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        topGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        topGrid.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        topGrid.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        topGrid.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        topGrid.Children.Add(driveBox);
        Grid.SetColumn(metadataSearchBox, 1);
        topGrid.Children.Add(metadataSearchBox);
        Grid.SetColumn(metadataSearchButton, 2);
        topGrid.Children.Add(metadataSearchButton);
        Grid.SetRow(metadataSearchProgress, 1);
        Grid.SetColumn(metadataSearchProgress, 1);
        Grid.SetColumnSpan(metadataSearchProgress, 2);
        topGrid.Children.Add(metadataSearchProgress);
        Grid.SetRow(metadataSearchStatusText, 2);
        Grid.SetColumn(metadataSearchStatusText, 1);
        Grid.SetColumnSpan(metadataSearchStatusText, 2);
        topGrid.Children.Add(metadataSearchStatusText);
        form.Children.Add(topGrid);

        var mainGrid = new Grid { ColumnSpacing = 18 };
        Grid.SetRow(mainGrid, 1);
        mainGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(240) });
        mainGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        mainGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(360) });
        form.Children.Add(mainGrid);

        var coverPanel = new Grid { RowSpacing = 8 };
        coverPanel.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        coverPanel.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        coverPanel.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        coverPanel.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        var coverFrame = new Border
        {
            Width = 220,
            Height = 220,
            Background = new Microsoft.UI.Xaml.Media.SolidColorBrush(Microsoft.UI.Colors.Transparent),
            BorderBrush = new Microsoft.UI.Xaml.Media.SolidColorBrush(Microsoft.UI.Colors.DimGray),
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(6),
            Child = new Grid
            {
                Children =
                {
                    new FontIcon
                    {
                        FontSize = 96,
                        Glyph = "\uE8D6"
                    },
                    coverPreviewImage
                }
            }
        };
        coverBox.MaxDropDownHeight = Math.Max(160, contentHeight / 2);
        coverPanel.Children.Add(coverFrame);
        Grid.SetRow(coverPreviewStatusText, 1);
        coverPanel.Children.Add(coverPreviewStatusText);
        Grid.SetRow(coverBox, 2);
        coverPanel.Children.Add(coverBox);
        var previewControlPanel = new Grid { ColumnSpacing = 8 };
        previewControlPanel.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        previewControlPanel.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        previewControlPanel.Children.Add(importPlaybackStatusText);
        Grid.SetColumn(previewStopButton, 1);
        previewControlPanel.Children.Add(previewStopButton);
        Grid.SetRow(previewControlPanel, 3);
        coverPanel.Children.Add(previewControlPanel);
        mainGrid.Children.Add(new ScrollViewer
        {
            Content = coverPanel,
            HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled,
            VerticalScrollBarVisibility = ScrollBarVisibility.Auto
        });

        Grid.SetColumn(metadataList, 1);
        mainGrid.Children.Add(metadataList);

        var detailPanel = new Grid { RowSpacing = 10 };
        detailPanel.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        detailPanel.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });
        Grid.SetColumn(detailPanel, 2);
        mainGrid.Children.Add(detailPanel);

        var fieldsPanel = new StackPanel { Spacing = 10 };
        fieldsPanel.Children.Add(workTitleBox);
        fieldsPanel.Children.Add(releaseTitleBox);
        fieldsPanel.Children.Add(creatorBox);
        fieldsPanel.Children.Add(workKindBox);
        fieldsPanel.Children.Add(creatorRoleBox);
        fieldsPanel.Children.Add(tagsBox);
        detailPanel.Children.Add(fieldsPanel);
        Grid.SetRow(trackPreviewList, 1);
        detailPanel.Children.Add(trackPreviewList);

        var dialog = new ContentDialog
        {
            XamlRoot = XamlRoot,
            Title = "オーディオCDを取り込む",
            Content = form,
            PrimaryButtonText = "取り込む",
            CloseButtonText = "キャンセル",
            DefaultButton = ContentDialogButton.None,
            MinWidth = dialogWidth,
            MaxWidth = dialogWidth
        };
        dialog.Translation = new Vector3((float)Math.Max(0, (availableWidth - dialogWidth) / 2), 0, 0);
        dialog.Resources["ContentDialogMinWidth"] = dialogWidth;
        dialog.Resources["ContentDialogMaxWidth"] = dialogWidth;
        dialog.Resources["ContentDialogMaxHeight"] = dialogHeight;
        dialog.Opened += async (_, _) =>
        {
            dialogIsOpen = true;
            try
            {
                await LoadInitialMetadataAsync();
            }
            catch (Exception ex)
            {
                if (dialogIsOpen)
                {
                    metadataSearchStatusText.Text = $"候補の読み込みに失敗しました: {ex.Message}";
                    metadataSearchProgress.Visibility = Visibility.Collapsed;
                    metadataSearchButton.IsEnabled = true;
                    metadataList.IsEnabled = true;
                }
            }
        };
        dialog.Closed += (_, _) =>
        {
            dialogIsOpen = false;
        };

        ContentDialogResult result;
        try
        {
            result = await dialog.ShowAsync();
        }
        finally
        {
            if (importPreviewStarted)
            {
                StopImportTrackPreview("プレビューを停止しました。");
            }
            else
            {
                importPreviewCancellation?.Dispose();
                importPreviewCancellation = null;
            }
        }

        if (result != ContentDialogResult.Primary)
        {
            SetStatus("待機中");
            return;
        }

        if (driveBox.SelectedItem is CompactDiscDrive drive)
        {
            selectedDrive = drive;
        }

        var releaseId = Guid.NewGuid().ToString("n");
        var releaseDirectory = _libraryStore.CreateReleaseDirectory(releaseId);
        discMetadata = await ResolveSelectedMetadataDetailAsync(selectedDrive, discMetadata);
        using var ripControl = new CdRipControl();
        using var ripCancellation = new CancellationTokenSource();
        _activeImportControl = ripControl;
        _activeImportCancellation = ripCancellation;
        var request = new CdRipRequest(
            selectedDrive,
            NormalizeRequired(workTitleBox.Text, defaultWorkTitle),
            NormalizeRequired(releaseTitleBox.Text, defaultReleaseTitle),
            NormalizeRequired(creatorBox.Text, defaultCreatorName),
            (workKindBox.SelectedItem as WorkKindOption)?.Value ?? defaultWorkKind,
            [(creatorRoleBox.SelectedItem as CreatorRoleOption)?.Value ?? defaultCreatorRole],
            ParseTags(tagsBox.Text),
            releaseDirectory,
            discMetadata,
            ripControl);

        try
        {
            ShowImportJob(request.ReleaseTitle, "準備中", "CD取り込みを開始しています", 0);
            SetStatus("CD取り込みを開始中");

            var progress = new Progress<CdRipProgress>(ripProgress =>
            {
                UpdateImportJobProgress(ripProgress);
                SetStatus(ripProgress.Message);
            });

            var release = await Task.Run(() => _cdRippingService.RipAsync(request, progress, ripCancellation.Token).GetAwaiter().GetResult(), ripCancellation.Token);
            await SaveCoverArtAsync(release, selectedCoverArt, releaseDirectory);
            _releases.Insert(0, release);
            await _libraryStore.SaveAsync(_releases);
            ApplyLibraryFilters(selectFirstIfNeeded: false);
            UpdateLibrarySummary();
            SelectRelease(release);
            SetStatus("CD取り込みが完了しました");
        }
        catch (OperationCanceledException)
        {
            SetStatus("CD取り込みをキャンセルしました");
            await ShowMessageAsync("CD取り込みをキャンセルしました", "途中まで作成されたファイルはリリース保存フォルダに残る場合があります。");
        }
        catch (Exception ex)
        {
            await ShowErrorAsync("CD取り込みに失敗しました", ex.Message);
            SetStatus("待機中");
        }
        finally
        {
            _activeImportControl = null;
            _activeImportCancellation = null;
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
        PauseImportJobButton.IsEnabled = true;
        ResumeImportJobButton.IsEnabled = false;
        CancelImportJobButton.IsEnabled = true;
        ImportJobTitleText.Text = "CDを取り込み中";
        ImportJobReleaseText.Text = releaseTitle;
        UpdateImportJobStep(trackText, detailText, percent);
    }

    private void HideImportJob()
    {
        ImportJobPanel.Visibility = Visibility.Collapsed;
        ImportJobProgressBar.Value = 0;
        PauseImportJobButton.IsEnabled = false;
        ResumeImportJobButton.IsEnabled = false;
        CancelImportJobButton.IsEnabled = false;
    }

    private void PauseImportJobButton_Click(object sender, RoutedEventArgs e)
    {
        _activeImportControl?.Pause();
        PauseImportJobButton.IsEnabled = false;
        ResumeImportJobButton.IsEnabled = true;
        SetStatus("CD取り込みを一時停止しました");
        UpdateImportJobStep("一時停止中", "再開ボタンで読み取りを続けます", ImportJobProgressBar.Value);
    }

    private void ResumeImportJobButton_Click(object sender, RoutedEventArgs e)
    {
        _activeImportControl?.Resume();
        PauseImportJobButton.IsEnabled = true;
        ResumeImportJobButton.IsEnabled = false;
        SetStatus("CD取り込みを再開しました");
    }

    private void CancelImportJobButton_Click(object sender, RoutedEventArgs e)
    {
        _activeImportCancellation?.Cancel();
        _activeImportControl?.Resume();
        CancelImportJobButton.IsEnabled = false;
        SetStatus("CD取り込みをキャンセル中");
        UpdateImportJobStep("キャンセル中", "現在の読み取りを停止しています", ImportJobProgressBar.Value);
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
        if (metadata is null)
        {
            return [];
        }

        var metadataCoverCandidates = CreateMetadataCoverCandidates(metadata);
        if (metadataCoverCandidates.Count > 0)
        {
            return metadataCoverCandidates;
        }

        if (!string.Equals(metadata.Source, "MusicBrainz", StringComparison.OrdinalIgnoreCase) ||
            string.IsNullOrWhiteSpace(metadata.SourceId))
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
        Action<CoverArtImage?> onSelected,
        Func<bool>? shouldUpdate = null)
    {
        coverBox.IsEnabled = false;
        var candidates = await LookupCoverArtCandidatesAsync(metadata);
        if (shouldUpdate?.Invoke() == false)
        {
            return;
        }

        var options = CreateCoverOptions(candidates);
        coverBox.ItemsSource = options;
        coverBox.SelectedItem = SelectDefaultCoverOption(options);
        coverBox.IsEnabled = true;
        onSelected(coverBox.SelectedItem is CoverOption option ? option.Image : null);
    }

    private static IReadOnlyList<CoverArtCandidate> CreateMetadataCoverCandidates(DiscMetadata metadata)
    {
        if (metadata.CoverImages.Count == 0)
        {
            return [];
        }

        return metadata.CoverImages
            .GroupBy(image => image.ImageUri)
            .Select(group => group.First())
            .Select((image, index) => new CoverArtCandidate(
                image,
                $"{metadata.Source}: cover",
                Score: 1000 - index,
                IsDefault: index == 0,
                Reason: $"{metadata.Source}画像"))
            .ToList();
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
        CompactDiscDrive drive,
        IProgress<string>? progress = null)
    {
        try
        {
            SetStatus("外部メタデータ候補を検索中");
            return await _externalMetadataSearchService.SearchAsync(keyword, drive.TableOfContents, progress);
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

    private void SearchBox_TextChanged(object sender, TextChangedEventArgs e)
    {
        ApplyLibraryFilters(selectFirstIfNeeded: true);
    }

    private void ClearSearchButton_Click(object sender, RoutedEventArgs e)
    {
        SearchBox.Text = "";
        SearchBox.Focus(FocusState.Programmatic);
    }

    private void SmartCollectionComboBox_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        ApplyLibraryFilters(selectFirstIfNeeded: true);
    }

    private void SortComboBox_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        ApplyLibraryFilters(selectFirstIfNeeded: false);
    }

    private void ApplyLibraryFilters(bool selectFirstIfNeeded)
    {
        if (SearchBox is null || SmartCollectionComboBox is null || SortComboBox is null)
        {
            return;
        }

        var query = SearchBox.Text.Trim();
        var smartCollection = GetSelectedComboTag(SmartCollectionComboBox, "all");
        var sortMode = GetSelectedComboTag(SortComboBox, "imported_desc");
        var filtered = _releases
            .Where(release => MatchesSearch(release, query))
            .Where(release => MatchesSmartCollection(release, smartCollection));

        filtered = ApplyLibrarySort(filtered, sortMode);

        var selectedRelease = _selectedRelease;
        _visibleReleases.Clear();
        foreach (var release in filtered)
        {
            _visibleReleases.Add(release);
        }

        SearchResultText.Text = $"{_visibleReleases.Count} 件";
        ClearSearchButton.IsEnabled = query.Length > 0;

        if (selectedRelease is not null && _visibleReleases.Contains(selectedRelease))
        {
            RecentReleasesView.SelectedItem = selectedRelease;
            return;
        }

        if (selectFirstIfNeeded)
        {
            SelectRelease(_visibleReleases.FirstOrDefault());
        }
    }

    private static string GetSelectedComboTag(ComboBox comboBox, string fallback)
    {
        return (comboBox.SelectedItem as ComboBoxItem)?.Tag?.ToString() ?? fallback;
    }

    private static bool MatchesSearch(LibraryRelease release, string query)
    {
        if (string.IsNullOrWhiteSpace(query))
        {
            return true;
        }

        var queryTokens = CreateSearchTokens(query);
        if (queryTokens.Count == 0)
        {
            return true;
        }

        var fields = new List<string?>
        {
            release.WorkTitle,
            release.ReleaseTitle,
            release.CreatorName,
            release.CreatorLine,
            release.Description,
            release.Genre
        };
        fields.AddRange(release.Tags);
        fields.AddRange(release.SearchAliases);
        foreach (var creator in release.Creators)
        {
            fields.Add(creator.Name);
            fields.AddRange(creator.Roles);
        }

        foreach (var track in release.Tracks)
        {
            fields.Add(track.Title);
            fields.Add(track.CreatorName);
            fields.Add(track.Description);
            fields.AddRange(track.SearchAliases);
        }

        var searchable = CreateSearchableText(fields);
        return queryTokens.All(token => searchable.Contains(token, StringComparison.OrdinalIgnoreCase));
    }

    private static bool MatchesSmartCollection(LibraryRelease release, string smartCollection)
    {
        return smartCollection switch
        {
            "recent" => GetLastPlayedAt(release) is not null,
            "unplayed" => release.PlayCount == 0 && release.Tracks.All(track => track.PlayCount == 0),
            "in_progress" => IsInProgress(release),
            "frequent" => GetPlayCount(release) > 0,
            "favorites" => release.IsFavorite || release.Tracks.Any(track => track.IsFavorite),
            _ => true
        };
    }

    private static IEnumerable<LibraryRelease> ApplyLibrarySort(IEnumerable<LibraryRelease> releases, string sortMode)
    {
        return sortMode switch
        {
            "last_played_desc" => releases
                .OrderByDescending(release => GetLastPlayedAt(release) ?? DateTimeOffset.MinValue)
                .ThenBy(release => release.ReleaseTitle, StringComparer.CurrentCultureIgnoreCase),
            "work_title" => releases
                .OrderBy(release => release.WorkTitle, StringComparer.CurrentCultureIgnoreCase)
                .ThenBy(release => release.ReleaseTitle, StringComparer.CurrentCultureIgnoreCase),
            "release_title" => releases
                .OrderBy(release => release.ReleaseTitle, StringComparer.CurrentCultureIgnoreCase)
                .ThenBy(release => release.CreatorName, StringComparer.CurrentCultureIgnoreCase),
            "creator" => releases
                .OrderBy(release => release.CreatorName, StringComparer.CurrentCultureIgnoreCase)
                .ThenBy(release => release.ReleaseTitle, StringComparer.CurrentCultureIgnoreCase),
            "duration_desc" => releases
                .OrderByDescending(release => release.TotalDuration)
                .ThenBy(release => release.ReleaseTitle, StringComparer.CurrentCultureIgnoreCase),
            _ => releases
                .OrderByDescending(release => release.ImportedAt)
                .ThenBy(release => release.ReleaseTitle, StringComparer.CurrentCultureIgnoreCase)
        };
    }

    private static DateTimeOffset? GetLastPlayedAt(LibraryRelease release)
    {
        return new[] { release.LastPlayedAt }
            .Concat(release.Tracks.Select(track => track.LastPlayedAt))
            .Where(value => value is not null)
            .Max();
    }

    private static int GetPlayCount(LibraryRelease release)
    {
        return release.PlayCount + release.Tracks.Sum(track => track.PlayCount);
    }

    private static bool IsInProgress(LibraryRelease release)
    {
        if (release.PlaybackPositionSeconds > 0 && release.Tracks.Count > 0)
        {
            return true;
        }

        return release.Tracks.Any(track =>
            track.PlaybackPositionSeconds > 0 &&
            (track.DurationSeconds == 0 || track.PlaybackPositionSeconds < Math.Max(0, track.DurationSeconds - 30)));
    }

    private static IReadOnlyList<string> CreateSearchTokens(string value)
    {
        return CreateSearchableText([value])
            .Split(' ', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries)
            .Distinct(StringComparer.OrdinalIgnoreCase)
            .ToList();
    }

    private static string CreateSearchableText(IEnumerable<string?> values)
    {
        var tokens = new List<string>();
        foreach (var value in values)
        {
            if (string.IsNullOrWhiteSpace(value))
            {
                continue;
            }

            var normalized = NormalizeSearchText(value);
            if (normalized.Length == 0)
            {
                continue;
            }

            tokens.Add(normalized);
            var romanized = RomanizeKana(normalized);
            if (!string.Equals(normalized, romanized, StringComparison.Ordinal))
            {
                tokens.Add(romanized);
            }
        }

        return string.Join(' ', tokens);
    }

    private static string NormalizeSearchText(string value)
    {
        var normalized = value.Normalize(NormalizationForm.FormKC).ToLowerInvariant();
        var builder = new StringBuilder(normalized.Length);
        foreach (var character in normalized)
        {
            var current = character;
            if (current is >= '\u30A1' and <= '\u30F6')
            {
                current = (char)(current - 0x60);
            }

            builder.Append(char.IsLetterOrDigit(current) || IsKana(current) ? current : ' ');
        }

        return string.Join(' ', builder.ToString()
            .Split(' ', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries));
    }

    private static bool IsKana(char value)
    {
        return value is >= '\u3040' and <= '\u309F';
    }

    private static string RomanizeKana(string value)
    {
        var builder = new StringBuilder(value.Length);
        for (var index = 0; index < value.Length; index++)
        {
            var current = value[index];
            if (current == 'っ' && index + 1 < value.Length)
            {
                var next = RomanizeKanaSyllable(value[index + 1].ToString());
                if (next.Length > 0)
                {
                    builder.Append(next[0]);
                }

                continue;
            }

            if (index + 1 < value.Length)
            {
                var pair = value.Substring(index, 2);
                var romanizedPair = RomanizeKanaSyllable(pair);
                if (romanizedPair.Length > 0)
                {
                    builder.Append(romanizedPair);
                    index++;
                    continue;
                }
            }

            var romanized = RomanizeKanaSyllable(current.ToString());
            builder.Append(romanized.Length == 0 ? current : romanized);
        }

        return builder.ToString();
    }

    private static string RomanizeKanaSyllable(string value)
    {
        return value switch
        {
            "きゃ" => "kya", "きゅ" => "kyu", "きょ" => "kyo",
            "しゃ" => "sha", "しゅ" => "shu", "しょ" => "sho",
            "ちゃ" => "cha", "ちゅ" => "chu", "ちょ" => "cho",
            "にゃ" => "nya", "にゅ" => "nyu", "にょ" => "nyo",
            "ひゃ" => "hya", "ひゅ" => "hyu", "ひょ" => "hyo",
            "みゃ" => "mya", "みゅ" => "myu", "みょ" => "myo",
            "りゃ" => "rya", "りゅ" => "ryu", "りょ" => "ryo",
            "ぎゃ" => "gya", "ぎゅ" => "gyu", "ぎょ" => "gyo",
            "じゃ" => "ja", "じゅ" => "ju", "じょ" => "jo",
            "びゃ" => "bya", "びゅ" => "byu", "びょ" => "byo",
            "ぴゃ" => "pya", "ぴゅ" => "pyu", "ぴょ" => "pyo",
            "あ" => "a", "い" => "i", "う" => "u", "え" => "e", "お" => "o",
            "か" => "ka", "き" => "ki", "く" => "ku", "け" => "ke", "こ" => "ko",
            "さ" => "sa", "し" => "shi", "す" => "su", "せ" => "se", "そ" => "so",
            "た" => "ta", "ち" => "chi", "つ" => "tsu", "て" => "te", "と" => "to",
            "な" => "na", "に" => "ni", "ぬ" => "nu", "ね" => "ne", "の" => "no",
            "は" => "ha", "ひ" => "hi", "ふ" => "fu", "へ" => "he", "ほ" => "ho",
            "ま" => "ma", "み" => "mi", "む" => "mu", "め" => "me", "も" => "mo",
            "や" => "ya", "ゆ" => "yu", "よ" => "yo",
            "ら" => "ra", "り" => "ri", "る" => "ru", "れ" => "re", "ろ" => "ro",
            "わ" => "wa", "を" => "wo", "ん" => "n",
            "が" => "ga", "ぎ" => "gi", "ぐ" => "gu", "げ" => "ge", "ご" => "go",
            "ざ" => "za", "じ" => "ji", "ず" => "zu", "ぜ" => "ze", "ぞ" => "zo",
            "だ" => "da", "ぢ" => "ji", "づ" => "zu", "で" => "de", "ど" => "do",
            "ば" => "ba", "び" => "bi", "ぶ" => "bu", "べ" => "be", "ぼ" => "bo",
            "ぱ" => "pa", "ぴ" => "pi", "ぷ" => "pu", "ぺ" => "pe", "ぽ" => "po",
            "ぁ" => "a", "ぃ" => "i", "ぅ" => "u", "ぇ" => "e", "ぉ" => "o",
            "ゃ" => "ya", "ゅ" => "yu", "ょ" => "yo", "ー" => "",
            _ => ""
        };
    }

    private static string CreateReleaseStatsText(LibraryRelease release)
    {
        var parts = new List<string>
        {
            $"{release.TrackCount} トラック / {release.TotalDurationText}"
        };

        if (release.IsFavorite)
        {
            parts.Add("Favorite");
        }

        var playCount = GetPlayCount(release);
        if (playCount > 0)
        {
            parts.Add($"{playCount} plays");
        }

        if (GetLastPlayedAt(release) is { } lastPlayedAt)
        {
            parts.Add($"Last {lastPlayedAt:yyyy/MM/dd HH:mm}");
        }

        if (IsInProgress(release))
        {
            parts.Add("In progress");
        }

        return string.Join(" · ", parts);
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
            FavoriteReleaseButton.IsEnabled = false;
            AddReleaseBookmarkButton.IsEnabled = false;
            ShowReleaseNotesButton.IsEnabled = false;
            EditReleaseMetadataButton.IsEnabled = false;
            ReleaseShuffleButton.IsEnabled = false;
            ShufflePlaybackButton.IsEnabled = false;
            SelectedCoverImage.Source = null;
            return;
        }

        SelectedReleaseTitleText.Text = release.ReleaseTitle;
        SelectedCreatorText.Text = release.CreatorLine;
        SelectedMetadataText.Text = release.MetadataLine;
        SelectedReleaseStatsText.Text = CreateReleaseStatsText(release);
        PlayReleaseButton.IsEnabled = release.Tracks.Count > 0;
        FavoriteReleaseButton.IsEnabled = true;
        AddReleaseBookmarkButton.IsEnabled = release.Tracks.Count > 0;
        ShowReleaseNotesButton.IsEnabled = true;
        EditReleaseMetadataButton.IsEnabled = true;
        ReleaseShuffleButton.IsEnabled = release.Tracks.Count > 0;
        ShufflePlaybackButton.IsEnabled = release.Tracks.Count > 0;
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

        SetReleasePaneOpen(isOpen: true);
    }

    private async void EditReleaseMetadataButton_Click(object sender, RoutedEventArgs e)
    {
        if (_selectedRelease is not null)
        {
            await ShowReleaseMetadataEditorAsync(_selectedRelease);
        }
    }

    private async void EditReleaseMetadataMenuItem_Click(object sender, RoutedEventArgs e)
    {
        if (sender is MenuFlyoutItem { Tag: LibraryRelease release })
        {
            await ShowReleaseMetadataEditorAsync(release);
        }
    }

    private async void FavoriteReleaseButton_Click(object sender, RoutedEventArgs e)
    {
        if (_selectedRelease is null)
        {
            return;
        }

        _selectedRelease.IsFavorite = !_selectedRelease.IsFavorite;
        await SaveLibraryStateAsync();
        SelectRelease(_selectedRelease);
        ApplyLibraryFilters(selectFirstIfNeeded: false);
    }

    private async void FavoriteTrackMenuItem_Click(object sender, RoutedEventArgs e)
    {
        if (sender is not MenuFlyoutItem { Tag: LibraryTrack track })
        {
            return;
        }

        track.IsFavorite = !track.IsFavorite;
        await SaveLibraryStateAsync();
        SelectRelease(FindReleaseForTrack(track) ?? _selectedRelease);
        ApplyLibraryFilters(selectFirstIfNeeded: false);
    }

    private async void SkipTrackMenuItem_Click(object sender, RoutedEventArgs e)
    {
        if (sender is not MenuFlyoutItem { Tag: LibraryTrack track })
        {
            return;
        }

        var release = FindReleaseForTrack(track);
        track.SkipCount++;
        track.LastSkippedAt = DateTimeOffset.Now;
        track.PlaybackHistory.Insert(0, new LibraryPlaybackEvent
        {
            TrackId = track.Id,
            PositionSeconds = track.PlaybackPositionSeconds,
            Kind = "skip"
        });

        if (release is not null)
        {
            release.SkipCount++;
            release.LastSkippedAt = DateTimeOffset.Now;
            release.PlaybackHistory.Insert(0, new LibraryPlaybackEvent
            {
                TrackId = track.Id,
                PositionSeconds = track.PlaybackPositionSeconds,
                Kind = "skip"
            });
        }

        await SaveLibraryStateAsync();
        SetStatus("スキップ履歴を記録しました");
        SelectRelease(release ?? _selectedRelease);
    }

    private async void AddBookmarkMenuItem_Click(object sender, RoutedEventArgs e)
    {
        if (sender is MenuFlyoutItem { Tag: LibraryTrack track })
        {
            await AddBookmarkOrMemoAsync(track, isMemo: false);
        }
    }

    private async void AddMemoMenuItem_Click(object sender, RoutedEventArgs e)
    {
        if (sender is MenuFlyoutItem { Tag: LibraryTrack track })
        {
            await AddBookmarkOrMemoAsync(track, isMemo: true);
        }
    }

    private async void AddReleaseBookmarkButton_Click(object sender, RoutedEventArgs e)
    {
        var track = _nowPlayingTrack is not null && ReferenceEquals(_nowPlayingRelease, _selectedRelease)
            ? _nowPlayingTrack
            : _selectedRelease?.Tracks.FirstOrDefault();
        if (track is not null)
        {
            await AddBookmarkOrMemoAsync(track, isMemo: false);
        }
    }

    private async void ShowTrackNotesMenuItem_Click(object sender, RoutedEventArgs e)
    {
        if (sender is MenuFlyoutItem { Tag: LibraryTrack track })
        {
            await ShowNotesAsync(FindReleaseForTrack(track), track);
        }
    }

    private async void ShowReleaseNotesButton_Click(object sender, RoutedEventArgs e)
    {
        await ShowNotesAsync(_selectedRelease, null);
    }

    private async Task AddBookmarkOrMemoAsync(LibraryTrack track, bool isMemo)
    {
        var release = FindReleaseForTrack(track);
        var position = ReferenceEquals(track, _nowPlayingTrack)
            ? CurrentPlaybackPositionSeconds()
            : Math.Max(0, track.PlaybackPositionSeconds);
        var input = new TextBox
        {
            Header = isMemo ? "Memo" : "Bookmark note",
            PlaceholderText = isMemo ? "メモ内容" : "場面名や補足",
            AcceptsReturn = true,
            TextWrapping = TextWrapping.Wrap,
            MinHeight = 96
        };

        var dialog = new ContentDialog
        {
            XamlRoot = XamlRoot,
            Title = isMemo ? "メモを追加" : "ブックマークを追加",
            Content = input,
            PrimaryButtonText = "保存",
            CloseButtonText = "キャンセル",
            DefaultButton = ContentDialogButton.Primary
        };
        var result = await dialog.ShowAsync();
        if (result != ContentDialogResult.Primary)
        {
            return;
        }

        if (isMemo)
        {
            var memo = new LibraryMemo
            {
                TrackId = track.Id,
                PositionSeconds = position,
                Text = string.IsNullOrWhiteSpace(input.Text) ? $"{track.Title} {FormatDurationText(position)}" : input.Text.Trim()
            };
            track.Memos.Add(memo);
            release?.Memos.Add(memo);
        }
        else
        {
            var bookmark = new LibraryBookmark
            {
                TrackId = track.Id,
                PositionSeconds = position,
                Title = string.IsNullOrWhiteSpace(input.Text) ? $"{track.Title} {FormatDurationText(position)}" : input.Text.Trim(),
                Note = input.Text.Trim()
            };
            track.Bookmarks.Add(bookmark);
            release?.Bookmarks.Add(bookmark);
        }

        await SaveLibraryStateAsync();
        SetStatus(isMemo ? "メモを保存しました" : "ブックマークを保存しました");
    }

    private async Task ShowNotesAsync(LibraryRelease? release, LibraryTrack? track)
    {
        if (release is null)
        {
            return;
        }

        var notes = new StackPanel { Spacing = 10 };
        IEnumerable<LibraryBookmark> bookmarks = track is null ? release.Bookmarks : track.Bookmarks;
        IEnumerable<LibraryMemo> memos = track is null ? release.Memos : track.Memos;

        foreach (var bookmark in bookmarks.OrderBy(item => item.PositionSeconds))
        {
            notes.Children.Add(new TextBlock
            {
                Text = $"🔖 {FormatDurationText(bookmark.PositionSeconds)} · {bookmark.Title}",
                TextWrapping = TextWrapping.Wrap
            });
        }

        foreach (var memo in memos.OrderBy(item => item.PositionSeconds))
        {
            notes.Children.Add(new TextBlock
            {
                Text = $"Memo {FormatDurationText(memo.PositionSeconds)} · {memo.Text}",
                TextWrapping = TextWrapping.Wrap
            });
        }

        if (notes.Children.Count == 0)
        {
            notes.Children.Add(new TextBlock { Text = "ブックマークとメモはまだありません。" });
        }

        var dialog = new ContentDialog
        {
            XamlRoot = XamlRoot,
            Title = track is null ? "Work のブックマークとメモ" : "Track のブックマークとメモ",
            Content = new ScrollViewer
            {
                MaxHeight = 420,
                Content = notes
            },
            CloseButtonText = "閉じる"
        };
        await dialog.ShowAsync();
    }

    private async Task ShowReleaseMetadataEditorAsync(LibraryRelease release)
    {
        if (!_releases.Contains(release))
        {
            return;
        }

        var originalWorkKind = release.WorkKind;
        var originalCreatorName = release.CreatorName;
        var originalCreators = CloneCreators(release.Creators);
        var originalTags = release.Tags.ToList();
        var originalDescription = release.Description;
        var originalAliases = release.SearchAliases.ToList();

        var kindBox = new ComboBox
        {
            Header = "Work kind",
            ItemsSource = WorkKindOptions,
            SelectedItem = FindWorkKindOption(release.WorkKind),
            HorizontalAlignment = HorizontalAlignment.Stretch
        };
        var tagsBox = new TextBox
        {
            Header = "Tags",
            Text = string.Join(", ", release.Tags),
            PlaceholderText = "comma / newline separated"
        };
        var descriptionBox = new TextBox
        {
            Header = "Description",
            Text = release.Description,
            PlaceholderText = "Searchable notes, synopsis, edition details",
            AcceptsReturn = true,
            TextWrapping = TextWrapping.Wrap,
            MinHeight = 78
        };
        var aliasesBox = new TextBox
        {
            Header = "Search aliases",
            Text = string.Join(", ", release.SearchAliases),
            PlaceholderText = "読み、ローマ字、別名を comma / newline separated"
        };
        var creatorRowsPanel = new StackPanel { Spacing = 12 };
        var creatorRows = new List<CreatorEditorRow>();
        var validationText = new TextBlock
        {
            FontSize = 12,
            Foreground = new Microsoft.UI.Xaml.Media.SolidColorBrush(Microsoft.UI.Colors.Firebrick),
            TextWrapping = TextWrapping.Wrap,
            Visibility = Visibility.Collapsed
        };

        void AddCreatorRow(string name, IEnumerable<string> roles)
        {
            var selectedRoles = roles
                .Where(role => !string.IsNullOrWhiteSpace(role))
                .ToHashSet(StringComparer.OrdinalIgnoreCase);
            if (selectedRoles.Count == 0)
            {
                selectedRoles.Add("other");
            }

            var nameBox = new TextBox
            {
                Header = "Creator",
                Text = name,
                PlaceholderText = "Creator name",
                HorizontalAlignment = HorizontalAlignment.Stretch
            };
            var roleChecks = new List<CheckBox>();
            var roleGrid = CreateCreatorRoleCheckGrid(selectedRoles, roleChecks);
            var removeButton = new Button
            {
                Width = 32,
                Height = 32,
                Padding = new Thickness(0),
                Background = new Microsoft.UI.Xaml.Media.SolidColorBrush(Microsoft.UI.Colors.Transparent),
                BorderThickness = new Thickness(0)
            };
            ToolTipService.SetToolTip(removeButton, "Creatorを削除");
            removeButton.Content = new FontIcon
            {
                FontSize = 14,
                Glyph = "\uE74D"
            };

            var headerGrid = new Grid { ColumnSpacing = 8 };
            headerGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            headerGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            headerGrid.Children.Add(nameBox);
            Grid.SetColumn(removeButton, 1);
            headerGrid.Children.Add(removeButton);

            var rowPanel = new StackPanel { Spacing = 6 };
            rowPanel.Children.Add(headerGrid);
            rowPanel.Children.Add(new TextBlock
            {
                Text = "Roles",
                FontSize = 12,
                Foreground = new Microsoft.UI.Xaml.Media.SolidColorBrush(Microsoft.UI.Colors.DimGray)
            });
            rowPanel.Children.Add(roleGrid);
            var row = new CreatorEditorRow(rowPanel, nameBox, roleChecks);
            creatorRows.Add(row);
            creatorRowsPanel.Children.Add(rowPanel);

            removeButton.Click += (_, _) =>
            {
                if (creatorRows.Count <= 1)
                {
                    validationText.Text = "Creatorは1件以上必要です。";
                    validationText.Visibility = Visibility.Visible;
                    return;
                }

                creatorRows.Remove(row);
                creatorRowsPanel.Children.Remove(rowPanel);
                validationText.Visibility = Visibility.Collapsed;
            };
        }

        var sourceCreators = release.Creators.Count == 0
            ? new List<LibraryCreator> { new() { Name = release.CreatorName, Roles = ["other"] } }
            : release.Creators.ToList();
        foreach (var creator in sourceCreators)
        {
            AddCreatorRow(creator.Name, creator.Roles);
        }

        var addCreatorButton = new Button();
        var addCreatorContent = new StackPanel
        {
            Orientation = Orientation.Horizontal,
            Spacing = 8
        };
        addCreatorContent.Children.Add(new FontIcon
        {
            FontSize = 14,
            Glyph = "\uE710"
        });
        addCreatorContent.Children.Add(new TextBlock
        {
            Text = "Creatorを追加"
        });
        addCreatorButton.Content = addCreatorContent;
        addCreatorButton.Click += (_, _) =>
        {
            AddCreatorRow("", ["other"]);
        };

        var contentPanel = new StackPanel { Spacing = 14 };
        contentPanel.Children.Add(kindBox);
        contentPanel.Children.Add(creatorRowsPanel);
        contentPanel.Children.Add(addCreatorButton);
        contentPanel.Children.Add(tagsBox);
        contentPanel.Children.Add(descriptionBox);
        contentPanel.Children.Add(aliasesBox);
        contentPanel.Children.Add(validationText);

        var dialog = new ContentDialog
        {
            XamlRoot = XamlRoot,
            Title = "メタデータを編集",
            Content = new ScrollViewer
            {
                Width = Math.Min(Math.Max(ActualWidth - 160, 460), 640),
                MaxHeight = Math.Min(Math.Max(ActualHeight - 220, 360), 620),
                HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled,
                VerticalScrollBarVisibility = ScrollBarVisibility.Auto,
                Content = contentPanel
            },
            PrimaryButtonText = "保存",
            CloseButtonText = "キャンセル",
            DefaultButton = ContentDialogButton.Primary
        };

        dialog.PrimaryButtonClick += (_, args) =>
        {
            var creators = ReadCreatorRows(creatorRows).ToList();
            if (creators.Count == 0)
            {
                validationText.Text = "Creator名を1件以上入力してください。";
                validationText.Visibility = Visibility.Visible;
                args.Cancel = true;
                return;
            }

            if (creators.Any(creator => creator.Roles.Count == 0))
            {
                validationText.Text = "各Creatorに1つ以上のroleを選択してください。";
                validationText.Visibility = Visibility.Visible;
                args.Cancel = true;
            }
        };

        var result = await dialog.ShowAsync();
        if (result != ContentDialogResult.Primary)
        {
            return;
        }

        release.WorkKind = (kindBox.SelectedItem as WorkKindOption)?.Value ?? "other";
        release.Creators = new ObservableCollection<LibraryCreator>(ReadCreatorRows(creatorRows));
        release.CreatorName = string.Join(" / ", release.Creators.Select(creator => creator.Name));
        release.Tags = new ObservableCollection<string>(ParseTags(tagsBox.Text));
        release.Description = descriptionBox.Text.Trim();
        release.SearchAliases = new ObservableCollection<string>(ParseTags(aliasesBox.Text));

        try
        {
            await _libraryStore.SaveAsync(_releases);
            ApplyLibraryFilters(selectFirstIfNeeded: false);
            RefreshRecentReleaseBindings();
            SelectRelease(release);
            SetStatus("メタデータを保存しました");
        }
        catch (Exception ex)
        {
            release.WorkKind = originalWorkKind;
            release.CreatorName = originalCreatorName;
            release.Creators = new ObservableCollection<LibraryCreator>(originalCreators);
            release.Tags = new ObservableCollection<string>(originalTags);
            release.Description = originalDescription;
            release.SearchAliases = new ObservableCollection<string>(originalAliases);
            ApplyLibraryFilters(selectFirstIfNeeded: false);
            RefreshRecentReleaseBindings();
            SelectRelease(release);
            await ShowErrorAsync("メタデータを保存できませんでした", ex.Message);
        }
    }

    private async Task ConfirmDeleteReleaseAsync(LibraryRelease release)
    {
        if (!_releases.Contains(release))
        {
            return;
        }

        var stats = GetReleaseDeleteStats(release);
        var deleteLocalAssetsCheckBox = new CheckBox
        {
            Content = "ローカル音声ファイルとカバー画像も削除する",
            Margin = new Thickness(0, 10, 0, 0)
        };
        var irreversibleText = new TextBlock
        {
            Text = "ファイルも削除すると元に戻せません。Audixa のリリース保存フォルダ内のAssetだけを削除します。",
            FontSize = 12,
            Opacity = 0.78,
            TextWrapping = TextWrapping.Wrap,
            Visibility = Visibility.Collapsed
        };
        var content = new StackPanel { Spacing = 8 };
        content.Children.Add(new TextBlock
        {
            Text = release.ReleaseTitle,
            FontSize = 16,
            FontWeight = Microsoft.UI.Text.FontWeights.SemiBold,
            TextWrapping = TextWrapping.Wrap
        });
        content.Children.Add(new TextBlock
        {
            Text = release.CreatorName,
            Opacity = 0.78,
            TextWrapping = TextWrapping.Wrap
        });
        content.Children.Add(new TextBlock
        {
            Text = $"{release.TrackCount} トラック / {stats.AssetCount} Asset / {stats.LocalFileSizeText}",
            FontSize = 12,
            Opacity = 0.78
        });
        content.Children.Add(new TextBlock
        {
            Text = "通常削除ではライブラリの一覧から外すだけで、音声ファイルは残ります。",
            FontSize = 12,
            TextWrapping = TextWrapping.Wrap
        });
        content.Children.Add(deleteLocalAssetsCheckBox);
        content.Children.Add(irreversibleText);

        var dialog = new ContentDialog
        {
            XamlRoot = XamlRoot,
            Title = "このリリースを削除しますか？",
            Content = content,
            PrimaryButtonText = "削除",
            CloseButtonText = "キャンセル",
            DefaultButton = ContentDialogButton.Close
        };

        deleteLocalAssetsCheckBox.Checked += (_, _) =>
        {
            irreversibleText.Visibility = Visibility.Visible;
            dialog.PrimaryButtonText = "完全に削除";
        };
        deleteLocalAssetsCheckBox.Unchecked += (_, _) =>
        {
            irreversibleText.Visibility = Visibility.Collapsed;
            dialog.PrimaryButtonText = "削除";
        };

        var result = await dialog.ShowAsync();
        if (result != ContentDialogResult.Primary)
        {
            return;
        }

        await DeleteReleaseAsync(release, deleteLocalAssetsCheckBox.IsChecked == true);
    }

    private async Task DeleteReleaseAsync(LibraryRelease release, bool deleteLocalAssets)
    {
        var index = _releases.IndexOf(release);
        if (index < 0)
        {
            return;
        }

        var nextSelection = _releases.ElementAtOrDefault(index + 1) ??
            _releases.ElementAtOrDefault(index - 1);
        var wasSelected = ReferenceEquals(_selectedRelease, release);

        if (ReleaseIntersectsPlayQueue(release))
        {
            StopPlayback();
        }

        _releases.RemoveAt(index);
        if (wasSelected)
        {
            SelectRelease(nextSelection);
        }

        UpdateLibrarySummary();

        try
        {
            await _libraryStore.SaveAsync(_releases);
        }
        catch (Exception ex)
        {
            _releases.Insert(Math.Min(index, _releases.Count), release);
            if (wasSelected)
            {
                SelectRelease(release);
            }

            UpdateLibrarySummary();
            await ShowErrorAsync("リリースを削除できませんでした", ex.Message);
            return;
        }

        if (deleteLocalAssets)
        {
            ClearPendingDeletedRelease();
            try
            {
                DeleteLocalReleaseAssets(release);
                SetStatus("リリースとローカルAssetを削除しました");
            }
            catch (Exception ex)
            {
                await ShowErrorAsync(
                    "ローカルAssetを削除できませんでした",
                    $"ライブラリからは削除しましたが、一部のファイルが残っている可能性があります。\n{ex.Message}");
            }

            return;
        }

        ShowDeleteUndo(release, index);
        SetStatus("リリースをライブラリから削除しました");
    }

    private void ShowDeleteUndo(LibraryRelease release, int index)
    {
        ClearPendingDeletedRelease();

        _pendingDeletedRelease = new PendingDeletedRelease(release, index);
        DeleteUndoInfoBar.Title = "リリースを削除しました";
        DeleteUndoInfoBar.Message = $"「{release.ReleaseTitle}」をライブラリから削除しました。";
        DeleteUndoInfoBar.IsOpen = true;

        _deleteUndoTimer = DispatcherQueue.CreateTimer();
        _deleteUndoTimer.Interval = TimeSpan.FromSeconds(30);
        _deleteUndoTimer.Tick += (_, _) =>
        {
            ClearPendingDeletedRelease();
        };
        _deleteUndoTimer.Start();
    }

    private async void UndoDeleteButton_Click(object sender, RoutedEventArgs e)
    {
        if (_pendingDeletedRelease is not { } pending ||
            _releases.Any(release => release.Id == pending.Release.Id))
        {
            ClearPendingDeletedRelease();
            return;
        }

        var insertIndex = Math.Min(pending.Index, _releases.Count);
        _releases.Insert(insertIndex, pending.Release);
        UpdateLibrarySummary();
        SelectRelease(pending.Release);

        try
        {
            await _libraryStore.SaveAsync(_releases);
            ClearPendingDeletedRelease();
            SetStatus("リリースを復元しました");
        }
        catch (Exception ex)
        {
            _releases.Remove(pending.Release);
            UpdateLibrarySummary();
            SelectRelease(_releases.FirstOrDefault());
            await ShowErrorAsync("リリースを復元できませんでした", ex.Message);
        }
    }

    private void ClearPendingDeletedRelease()
    {
        _deleteUndoTimer?.Stop();
        _deleteUndoTimer = null;
        _pendingDeletedRelease = null;
        DeleteUndoInfoBar.IsOpen = false;
    }

    private void DeleteLocalReleaseAssets(LibraryRelease release)
    {
        if (string.IsNullOrWhiteSpace(release.Id))
        {
            return;
        }

        var releasesPath = Path.GetFullPath(_libraryStore.ReleasesPath);
        var releaseDirectory = Path.GetFullPath(_libraryStore.GetReleaseDirectory(release.Id));
        if (!IsPathInsideDirectory(releaseDirectory, releasesPath) || !Directory.Exists(releaseDirectory))
        {
            return;
        }

        Directory.Delete(releaseDirectory, recursive: true);
    }

    private ReleaseDeleteStats GetReleaseDeleteStats(LibraryRelease release)
    {
        var assetPaths = EnumerateReleaseAssetPaths(release).ToList();
        var localFileSize = assetPaths
            .Where(File.Exists)
            .Select(path => new FileInfo(path).Length)
            .Sum();
        return new ReleaseDeleteStats(assetPaths.Count, FormatByteSize(localFileSize));
    }

    private static IEnumerable<string> EnumerateReleaseAssetPaths(LibraryRelease release)
    {
        var paths = release.Tracks
            .Select(track => track.AssetPath)
            .Append(release.CoverAssetPath)
            .Where(path => !string.IsNullOrWhiteSpace(path))
            .Select(path => path!)
            .Distinct(StringComparer.OrdinalIgnoreCase);

        foreach (var path in paths)
        {
            yield return path;
        }
    }

    private static bool IsPathInsideDirectory(string path, string directory)
    {
        var comparison = OperatingSystem.IsWindows()
            ? StringComparison.OrdinalIgnoreCase
            : StringComparison.Ordinal;
        var normalizedDirectory = Path.TrimEndingDirectorySeparator(directory) + Path.DirectorySeparatorChar;
        var normalizedPath = Path.TrimEndingDirectorySeparator(path) + Path.DirectorySeparatorChar;
        return normalizedPath.StartsWith(normalizedDirectory, comparison);
    }

    private static string FormatByteSize(long bytes)
    {
        string[] units = ["B", "KB", "MB", "GB", "TB"];
        var value = (double)bytes;
        var unitIndex = 0;
        while (value >= 1024 && unitIndex < units.Length - 1)
        {
            value /= 1024;
            unitIndex++;
        }

        return unitIndex == 0
            ? $"{bytes} {units[unitIndex]}"
            : $"{value:0.0} {units[unitIndex]}";
    }

    private bool ReleaseIntersectsPlayQueue(LibraryRelease release)
    {
        if (_playQueue.Count == 0)
        {
            return false;
        }

        var trackIds = release.Tracks.Select(track => track.Id).ToHashSet(StringComparer.OrdinalIgnoreCase);
        return _playQueue.Any(track => trackIds.Contains(track.Id));
    }

    private void StopPlayback()
    {
        SaveCurrentPlaybackPosition();
        PlayerElement.MediaPlayer.Pause();
        PlayerElement.MediaPlayer.Source = null;
        _nowPlayingRelease = null;
        _nowPlayingTrack = null;
        _playQueue = [];
        _playQueueIndex = -1;
        _playbackPersistenceTicks = 0;
        NowPlayingTitleText.Text = "停止中";
        NowPlayingReleaseText.Text = "リリースまたはトラックを選択";
        NowPlayingCoverImage.Source = null;
        UpdatePlaybackUi();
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
        PlayQueue([track], 0);
    }

    private void PlayQueue(List<LibraryTrack> tracks, int startIndex)
    {
        if (tracks.Count == 0 || startIndex < 0 || startIndex >= tracks.Count)
        {
            return;
        }

        SaveCurrentPlaybackPosition();
        _playQueue = tracks;
        _playQueueIndex = startIndex;
        _playbackPersistenceTicks = 0;
        PlayCurrentQueueItem();
    }

    private void MediaPlayer_MediaEnded(MediaPlayer sender, object args)
    {
        DispatcherQueue.TryEnqueue(() =>
        {
            CompleteCurrentPlaybackItem();
            if (_playQueueIndex + 1 >= _playQueue.Count)
            {
                SetStatus("待機中");
                UpdatePlaybackUi();
                _ = SaveLibraryStateAsync();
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
        var release = FindReleaseForTrack(track);
        if (!File.Exists(track.AssetPath))
        {
            _ = ShowErrorAsync("トラックファイルが見つかりません", track.AssetPath);
            return;
        }

        _nowPlayingTrack = track;
        _nowPlayingRelease = release;
        RecordPlaybackStart(release, track);
        PlayerElement.MediaPlayer.Source = MediaSource.CreateFromUri(new Uri(track.AssetPath));
        if (track.PlaybackPositionSeconds > 0 && (track.DurationSeconds == 0 || track.PlaybackPositionSeconds < track.DurationSeconds - 5))
        {
            PlayerElement.MediaPlayer.PlaybackSession.Position = TimeSpan.FromSeconds(track.PlaybackPositionSeconds);
        }

        PlayerElement.MediaPlayer.Play();

        NowPlayingTitleText.Text = $"{track.TrackNumber:00}. {track.Title}";
        NowPlayingReleaseText.Text = release is null
            ? "ローカルライブラリ"
            : $"{release.ReleaseTitle} · {release.CreatorName}";
        NowPlayingCoverImage.Source = CreateBitmapImage(release?.CoverAssetPath);
        UpdatePlaybackUi();
        SetStatus("再生中");
        _ = SaveLibraryStateAsync();
    }

    private void PlayPauseButton_Click(object sender, RoutedEventArgs e)
    {
        var player = PlayerElement.MediaPlayer;
        if (player.Source is null)
        {
            if (_selectedRelease is { Tracks.Count: > 0 } release)
            {
                PlayQueue(release.Tracks.ToList(), 0);
            }

            return;
        }

        if (player.PlaybackSession.PlaybackState == MediaPlaybackState.Playing)
        {
            SaveCurrentPlaybackPosition();
            player.Pause();
            SetStatus("待機中");
        }
        else
        {
            player.Play();
            SetStatus("再生中");
        }

        UpdatePlaybackUi();
    }

    private void PreviousTrackButton_Click(object sender, RoutedEventArgs e)
    {
        if (_playQueue.Count == 0 || _playQueueIndex < 0)
        {
            return;
        }

        SaveCurrentPlaybackPosition();
        if (CurrentPlaybackPositionSeconds() > 3 || _playQueueIndex == 0)
        {
            PlayerElement.MediaPlayer.PlaybackSession.Position = TimeSpan.Zero;
            UpdatePlaybackUi();
            return;
        }

        _playQueueIndex--;
        PlayCurrentQueueItem();
    }

    private void NextTrackButton_Click(object sender, RoutedEventArgs e)
    {
        if (_playQueueIndex < 0 || _playQueueIndex + 1 >= _playQueue.Count)
        {
            return;
        }

        SaveCurrentPlaybackPosition();
        _playQueueIndex++;
        PlayCurrentQueueItem();
    }

    private void StopPlaybackButton_Click(object sender, RoutedEventArgs e)
    {
        StopPlayback();
    }

    private void StopPlaybackMenuItem_Click(object sender, RoutedEventArgs e)
    {
        StopPlayback();
    }

    private void MuteButton_Click(object sender, RoutedEventArgs e)
    {
        PlayerElement.MediaPlayer.IsMuted = !PlayerElement.MediaPlayer.IsMuted;
        UpdatePlaybackUi();
    }

    private void OpenNowPlayingReleaseButton_Click(object sender, RoutedEventArgs e)
    {
        if (_nowPlayingRelease is null)
        {
            return;
        }

        SelectRelease(_nowPlayingRelease);
        SetReleasePaneOpen(isOpen: true);
    }

    private void PlaybackPositionSlider_PointerPressed(object sender, PointerRoutedEventArgs e)
    {
        _isSeekingPlayback = true;
    }

    private void PlaybackPositionSlider_PointerReleased(object sender, PointerRoutedEventArgs e)
    {
        SeekToPlaybackSliderValue();
        _isSeekingPlayback = false;
    }

    private void PlaybackPositionSlider_ValueChanged(object sender, RangeBaseValueChangedEventArgs e)
    {
        if (_isUpdatingPlaybackUi)
        {
            return;
        }

        if (!_isSeekingPlayback && PlaybackPositionSlider.FocusState == FocusState.Unfocused)
        {
            return;
        }

        SeekToPlaybackSliderValue();
    }

    private void SeekToPlaybackSliderValue()
    {
        if (PlayerElement.MediaPlayer.Source is null || CurrentPlaybackDurationSeconds() <= 0)
        {
            return;
        }

        var position = Math.Clamp(PlaybackPositionSlider.Value, 0, PlaybackPositionSlider.Maximum);
        PlayerElement.MediaPlayer.PlaybackSession.Position = TimeSpan.FromSeconds(position);
        if (_nowPlayingTrack is not null)
        {
            _nowPlayingTrack.PlaybackPositionSeconds = (int)Math.Round(position);
        }

        UpdatePlaybackUi();
    }

    private void UpdatePlaybackUi()
    {
        var player = PlayerElement.MediaPlayer;
        var hasSource = player.Source is not null;
        var positionSeconds = hasSource ? CurrentPlaybackPositionSeconds() : 0;
        var durationSeconds = hasSource ? CurrentPlaybackDurationSeconds() : 0;

        CurrentPlaybackTimeText.Text = FormatDurationText(positionSeconds);
        TotalPlaybackTimeText.Text = FormatDurationText(durationSeconds);

        _isUpdatingPlaybackUi = true;
        try
        {
            PlaybackPositionSlider.IsEnabled = hasSource && durationSeconds > 0;
            PlaybackPositionSlider.Maximum = Math.Max(1, durationSeconds);
            PlaybackPositionSlider.Value = Math.Clamp(positionSeconds, 0, PlaybackPositionSlider.Maximum);
        }
        finally
        {
            _isUpdatingPlaybackUi = false;
        }

        var isPlaying = player.PlaybackSession.PlaybackState == MediaPlaybackState.Playing;
        PlayPauseGlyph.Glyph = isPlaying ? "\uE769" : "\uE768";
        PlayPauseGlyph.Margin = isPlaying ? new Thickness(0) : new Thickness(3, 0, 0, 0);
        PlayPauseButton.IsEnabled = hasSource || _selectedRelease is { Tracks.Count: > 0 };
        StopPlaybackButton.IsEnabled = hasSource || _playQueue.Count > 0;
        PreviousTrackButton.IsEnabled = _playQueueIndex > 0 || (_playQueueIndex == 0 && positionSeconds > 0);
        NextTrackButton.IsEnabled = _playQueueIndex >= 0 && _playQueueIndex + 1 < _playQueue.Count;
        OpenNowPlayingReleaseButton.IsEnabled = _nowPlayingRelease is not null;
        MuteGlyph.Glyph = player.IsMuted ? "\uE74F" : "\uE767";
    }

    private int CurrentPlaybackDurationSeconds()
    {
        if (_nowPlayingTrack is { DurationSeconds: > 0 } track)
        {
            return track.DurationSeconds;
        }

        var naturalDuration = PlayerElement.MediaPlayer.PlaybackSession.NaturalDuration;
        return naturalDuration > TimeSpan.Zero
            ? Math.Max(0, (int)Math.Round(naturalDuration.TotalSeconds))
            : 0;
    }

    private void PlaybackProgressTimer_Tick(Microsoft.UI.Dispatching.DispatcherQueueTimer sender, object args)
    {
        UpdatePlaybackUi();
        if (_nowPlayingTrack is null ||
            PlayerElement.MediaPlayer.PlaybackSession.PlaybackState != MediaPlaybackState.Playing)
        {
            return;
        }

        _playbackPersistenceTicks++;
        if (_playbackPersistenceTicks < 5)
        {
            return;
        }

        _playbackPersistenceTicks = 0;
        SaveCurrentPlaybackPosition();
        _ = SaveLibraryStateAsync();
    }

    private void SaveCurrentPlaybackPosition()
    {
        if (_nowPlayingTrack is null)
        {
            return;
        }

        var position = CurrentPlaybackPositionSeconds();
        _nowPlayingTrack.PlaybackPositionSeconds = position;
        if (_nowPlayingRelease is not null)
        {
            _nowPlayingRelease.LastPlayedTrackId = _nowPlayingTrack.Id;
            _nowPlayingRelease.PlaybackPositionSeconds = position;
        }
    }

    private int CurrentPlaybackPositionSeconds()
    {
        return Math.Max(0, (int)Math.Round(PlayerElement.MediaPlayer.PlaybackSession.Position.TotalSeconds));
    }

    private void RecordPlaybackStart(LibraryRelease? release, LibraryTrack track)
    {
        var now = DateTimeOffset.Now;
        track.PlayCount++;
        track.LastPlayedAt = now;
        track.PlaybackHistory.Insert(0, new LibraryPlaybackEvent
        {
            TrackId = track.Id,
            PositionSeconds = Math.Max(0, track.PlaybackPositionSeconds),
            OccurredAt = now,
            Kind = "play"
        });

        if (release is null)
        {
            return;
        }

        release.PlayCount++;
        release.LastPlayedAt = now;
        release.LastPlayedTrackId = track.Id;
        release.PlaybackHistory.Insert(0, new LibraryPlaybackEvent
        {
            TrackId = track.Id,
            PositionSeconds = Math.Max(0, track.PlaybackPositionSeconds),
            OccurredAt = now,
            Kind = "play"
        });
    }

    private void CompleteCurrentPlaybackItem()
    {
        if (_nowPlayingTrack is null)
        {
            return;
        }

        _nowPlayingTrack.PlaybackPositionSeconds = 0;
        if (_nowPlayingRelease is not null)
        {
            _nowPlayingRelease.PlaybackPositionSeconds = 0;
        }
    }

    private LibraryRelease? FindReleaseForTrack(LibraryTrack track)
    {
        return _releases.FirstOrDefault(release => release.Tracks.Any(candidate => candidate.Id == track.Id));
    }

    private async Task SaveLibraryStateAsync()
    {
        try
        {
            await _libraryStore.SaveAsync(_releases);
            ApplyLibraryFilters(selectFirstIfNeeded: false);
        }
        catch
        {
            // Playback state is useful but should not interrupt playback.
        }
    }

    private static string FormatDurationText(int seconds)
    {
        var duration = TimeSpan.FromSeconds(Math.Max(0, seconds));
        return duration.TotalHours >= 1
            ? $"{(int)duration.TotalHours}:{duration.Minutes:00}:{duration.Seconds:00}"
            : $"{duration.Minutes}:{duration.Seconds:00}";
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

    private async void SettingsButton_Click(object sender, RoutedEventArgs e)
    {
        await ShowSettingsDialogAsync();
    }

    private async Task ShowSettingsDialogAsync()
    {
        var content = new StackPanel { Spacing = 12 };
        content.Children.Add(new TextBlock
        {
            Text = "CDを挿入したときに別のアプリが開く場合は、Windows の自動再生設定でオーディオ CD の動作を確認してください。",
            TextWrapping = TextWrapping.Wrap
        });
        content.Children.Add(new TextBlock
        {
            Text = "iTunes が自動で開く場合は、Windows 側の自動再生設定に加えて、iTunes 内の「CDをセットしたとき」の設定も影響することがあります。",
            FontSize = 12,
            TextWrapping = TextWrapping.Wrap
        });

        var dialog = new ContentDialog
        {
            XamlRoot = XamlRoot,
            Title = "設定",
            Content = content,
            PrimaryButtonText = "自動再生設定を開く",
            CloseButtonText = "閉じる",
            DefaultButton = ContentDialogButton.Primary
        };

        var result = await dialog.ShowAsync();
        if (result == ContentDialogResult.Primary)
        {
            await OpenWindowsAutoplaySettingsAsync();
        }
    }

    private async Task OpenWindowsAutoplaySettingsAsync()
    {
        try
        {
            var launched = await Launcher.LaunchUriAsync(new Uri("ms-settings:autoplay"));
            if (launched)
            {
                return;
            }
        }
        catch
        {
            // Fall through to the manual navigation guidance below.
        }

        await ShowErrorAsync(
            "Windows の設定を開けませんでした",
            "設定アプリから「Bluetooth とデバイス」→「自動再生」を開いて確認してください。");
    }

    private void UpdateLibrarySummary()
    {
        var trackCount = _releases.Sum(release => release.Tracks.Count);
        LibrarySummaryText.Text = $"{_releases.Count} リリース · {trackCount} トラック";
    }

    private void SetStatus(string text)
    {
        StatusText.Text = text;
        StatusText.Visibility = string.IsNullOrWhiteSpace(text) || text == "待機中"
            ? Visibility.Collapsed
            : Visibility.Visible;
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

    private void RefreshRecentReleaseBindings()
    {
        var selected = RecentReleasesView.SelectedItem;
        RecentReleasesView.ItemsSource = null;
        RecentReleasesView.ItemsSource = _visibleReleases;
        RecentReleasesView.SelectedItem = selected;
    }

    private static Grid CreateCreatorRoleCheckGrid(
        ISet<string> selectedRoles,
        ICollection<CheckBox> roleChecks)
    {
        var grid = new Grid
        {
            ColumnSpacing = 12,
            RowSpacing = 2
        };
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });

        for (var index = 0; index < CreatorRoleOptions.Count; index++)
        {
            if (index % 2 == 0)
            {
                grid.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
            }

            var option = CreatorRoleOptions[index];
            var checkBox = new CheckBox
            {
                Content = option.Label,
                Tag = option.Value,
                IsChecked = selectedRoles.Contains(option.Value)
            };
            roleChecks.Add(checkBox);
            Grid.SetRow(checkBox, index / 2);
            Grid.SetColumn(checkBox, index % 2);
            grid.Children.Add(checkBox);
        }

        return grid;
    }

    private static IEnumerable<LibraryCreator> ReadCreatorRows(IEnumerable<CreatorEditorRow> rows)
    {
        return rows
            .Select(row =>
            {
                var name = row.NameBox.Text.Trim();
                var roles = row.RoleChecks
                    .Where(checkBox => checkBox.IsChecked == true)
                    .Select(checkBox => checkBox.Tag?.ToString())
                    .Where(role => !string.IsNullOrWhiteSpace(role))
                    .Select(role => role!)
                    .Distinct(StringComparer.OrdinalIgnoreCase)
                    .ToList();

                if (string.IsNullOrWhiteSpace(name))
                {
                    return null;
                }

                return new LibraryCreator
                {
                    Name = name,
                    Roles = new ObservableCollection<string>(roles.Count == 0 ? ["other"] : roles)
                };
            })
            .Where(creator => creator is not null)
            .Select(creator => creator!);
    }

    private static List<LibraryCreator> CloneCreators(IEnumerable<LibraryCreator> creators)
    {
        return creators
            .Select(creator => new LibraryCreator
            {
                Id = creator.Id,
                Name = creator.Name,
                Roles = new ObservableCollection<string>(creator.Roles)
            })
            .ToList();
    }

    private static string NormalizeRequired(string value, string fallback)
    {
        return string.IsNullOrWhiteSpace(value) ? fallback : value.Trim();
    }

    private static IReadOnlyList<string> ParseTags(string value)
    {
        return value
            .Split([',', '\n', '\r', ';'], StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries)
            .Where(tag => tag.Length > 0)
            .Distinct(StringComparer.CurrentCultureIgnoreCase)
            .OrderBy(tag => tag, StringComparer.CurrentCultureIgnoreCase)
            .ToList();
    }

    private static string InferWorkKind(DiscMetadata? metadata)
    {
        var haystack = $"{metadata?.ReleaseTitle} {metadata?.WorkTitle} {metadata?.Genre}".ToLowerInvariant();
        if (haystack.Contains("asmr", StringComparison.Ordinal))
        {
            return "asmr";
        }

        if (haystack.Contains("drama", StringComparison.Ordinal) || haystack.Contains("ドラマ", StringComparison.Ordinal))
        {
            return "drama";
        }

        if (haystack.Contains("audiobook", StringComparison.Ordinal) || haystack.Contains("朗読", StringComparison.Ordinal))
        {
            return "audiobook";
        }

        if (haystack.Contains("spoken", StringComparison.Ordinal))
        {
            return "spoken_word";
        }

        if (haystack.Contains("soundtrack", StringComparison.Ordinal) ||
            haystack.Contains("anime", StringComparison.Ordinal) ||
            haystack.Contains("music", StringComparison.Ordinal))
        {
            return "music";
        }

        return "other";
    }

    private static string InferCreatorRole(DiscMetadata? metadata)
    {
        var workKind = InferWorkKind(metadata);
        return workKind switch
        {
            "spoken_word" or "audiobook" => "narrator",
            "drama" or "asmr" => "circle",
            "music" => "performer",
            _ => "other"
        };
    }

    private static IReadOnlyList<string> InferTags(DiscMetadata? metadata)
    {
        var tags = new List<string> { "cd-import" };
        if (!string.IsNullOrWhiteSpace(metadata?.Genre))
        {
            tags.Add(metadata.Genre);
        }

        var kind = InferWorkKind(metadata);
        if (kind != "other")
        {
            tags.Add(kind);
        }

        return tags
            .Distinct(StringComparer.CurrentCultureIgnoreCase)
            .OrderBy(tag => tag, StringComparer.CurrentCultureIgnoreCase)
            .ToList();
    }

    private static WorkKindOption FindWorkKindOption(string value)
    {
        return WorkKindOptions.FirstOrDefault(option => option.Value == value) ??
            WorkKindOptions.First(option => option.Value == "other");
    }

    private static CreatorRoleOption FindCreatorRoleOption(string value)
    {
        return CreatorRoleOptions.FirstOrDefault(option => option.Value == value) ??
            CreatorRoleOptions.First(option => option.Value == "other");
    }

    private static List<MetadataOption> CreateMetadataOptions(IReadOnlyList<DiscMetadataCandidate> candidates)
    {
        var orderedCandidates = candidates
            .OrderByDescending(candidate => candidate.IsDefault)
            .ThenByDescending(candidate => candidate.Score)
            .ThenBy(candidate => candidate.Metadata.ReleaseTitle, StringComparer.CurrentCultureIgnoreCase)
            .ToList();

        var options = orderedCandidates
            .Select(candidate => new MetadataOption(
                candidate.ToString(),
                candidate.Metadata,
                candidate.Score,
                candidate.IsDefault,
                candidate.Reason,
                IsRecentlyAdded: false))
            .ToList();
        options.Add(MetadataOption.Manual);
        return options;
    }

    private static IReadOnlyList<MetadataOption> AddMetadataOptions(
        ObservableCollection<MetadataOption> options,
        IReadOnlyList<DiscMetadataCandidate> candidates)
    {
        var added = new List<MetadataOption>();
        foreach (var candidate in candidates)
        {
            if (options.Any(option => option.Metadata is not null &&
                string.Equals(option.Metadata.Source, candidate.Metadata.Source, StringComparison.OrdinalIgnoreCase) &&
                string.Equals(option.Metadata.SourceId, candidate.Metadata.SourceId, StringComparison.OrdinalIgnoreCase)))
            {
                continue;
            }

            var option = new MetadataOption(
                candidate.ToString(),
                candidate.Metadata,
                candidate.Score,
                candidate.IsDefault,
                candidate.Reason,
                IsRecentlyAdded: true);
            var insertIndex = Math.Max(0, options.Count - 1);
            options.Insert(insertIndex, option);
            added.Add(option);
        }

        return added;
    }

    private static MetadataOption SelectDefaultMetadataOption(IReadOnlyList<MetadataOption> options)
    {
        return options.FirstOrDefault(option => option.Metadata is not null) ?? options[0];
    }

    private static IReadOnlyList<ImportTrackPreview> CreateImportTrackPreviews(
        CompactDiscDrive drive,
        DiscMetadata? metadata)
    {
        var tracks = new List<ImportTrackPreview>();
        for (var trackNumber = drive.TableOfContents.FirstTrackNumber;
            trackNumber <= drive.TableOfContents.LastTrackNumber;
            trackNumber++)
        {
            var metadataTrack = metadata?.Tracks.FirstOrDefault(track => track.TrackNumber == trackNumber);
            tracks.Add(new ImportTrackPreview(
                trackNumber,
                metadataTrack?.Title ?? $"Track {trackNumber:00}",
                string.IsNullOrWhiteSpace(metadataTrack?.CreatorName) ? metadata?.CreatorName ?? "" : metadataTrack.CreatorName,
                metadataTrack?.DurationSeconds ?? drive.TableOfContents.GetTrackDurationSeconds(trackNumber)));
        }

        return tracks;
    }

    private static DataTemplate CreateMetadataOptionTemplate()
    {
        const string xaml = """
            <DataTemplate xmlns="http://schemas.microsoft.com/winfx/2006/xaml/presentation">
                <Grid Padding="12,10" ColumnSpacing="12">
                    <Grid.ColumnDefinitions>
                        <ColumnDefinition Width="*" />
                        <ColumnDefinition Width="Auto" />
                    </Grid.ColumnDefinitions>
                    <StackPanel Spacing="3">
                        <Grid ColumnSpacing="8">
                            <Grid.ColumnDefinitions>
                                <ColumnDefinition Width="*" />
                                <ColumnDefinition Width="Auto" />
                            </Grid.ColumnDefinitions>
                            <TextBlock
                                FontSize="14"
                                FontWeight="SemiBold"
                                Text="{Binding Title}"
                                TextTrimming="CharacterEllipsis" />
                            <StackPanel
                                Grid.Column="1"
                                Orientation="Horizontal"
                                Spacing="6">
                                <Border
                                    Padding="7,2"
                                    Background="{ThemeResource LayerFillColorDefaultBrush}"
                                    BorderBrush="{ThemeResource CardStrokeColorDefaultBrush}"
                                    BorderThickness="1"
                                    CornerRadius="4">
                                    <TextBlock
                                        FontSize="11"
                                        Text="{Binding SourceText}" />
                                </Border>
                                <Border
                                    Padding="7,2"
                                    Background="{ThemeResource AccentFillColorDefaultBrush}"
                                    CornerRadius="4"
                                    Visibility="{Binding RecommendedBadgeVisibility}">
                                    <TextBlock
                                        FontSize="11"
                                        Foreground="White"
                                        Text="推奨" />
                                </Border>
                                <Border
                                    Padding="7,2"
                                    Background="#107C10"
                                    CornerRadius="4"
                                    Visibility="{Binding NewBadgeVisibility}">
                                    <TextBlock
                                        FontSize="11"
                                        Foreground="White"
                                        Text="新規" />
                                </Border>
                            </StackPanel>
                        </Grid>
                        <TextBlock
                            Foreground="{ThemeResource TextFillColorSecondaryBrush}"
                            Text="{Binding Creator}"
                            TextTrimming="CharacterEllipsis" />
                        <TextBlock
                            FontSize="12"
                            Foreground="{ThemeResource TextFillColorTertiaryBrush}"
                            Text="{Binding DetailText}"
                            TextTrimming="CharacterEllipsis" />
                    </StackPanel>
                    <TextBlock
                        Grid.Column="1"
                        VerticalAlignment="Top"
                        FontSize="12"
                        Foreground="{ThemeResource TextFillColorSecondaryBrush}"
                        Text="{Binding ScoreText}" />
                </Grid>
            </DataTemplate>
            """;
        return (DataTemplate)XamlReader.Load(xaml);
    }

    private static DataTemplate CreateImportTrackTemplate()
    {
        const string xaml = """
            <DataTemplate xmlns="http://schemas.microsoft.com/winfx/2006/xaml/presentation">
                <Grid Height="36" ColumnSpacing="8">
                    <Grid.ColumnDefinitions>
                        <ColumnDefinition Width="30" />
                        <ColumnDefinition Width="34" />
                        <ColumnDefinition Width="*" />
                        <ColumnDefinition Width="58" />
                    </Grid.ColumnDefinitions>
                    <FontIcon
                        Grid.Column="0"
                        FontSize="13"
                        Glyph="&#xE768;" />
                    <TextBlock
                        Grid.Column="1"
                        VerticalAlignment="Center"
                        FontSize="12"
                        Foreground="{ThemeResource TextFillColorSecondaryBrush}"
                        Text="{Binding TrackNumberText}" />
                    <StackPanel Grid.Column="2" VerticalAlignment="Center">
                        <TextBlock
                            FontSize="13"
                            Text="{Binding Title}"
                            TextTrimming="CharacterEllipsis" />
                        <TextBlock
                            FontSize="11"
                            Foreground="{ThemeResource TextFillColorTertiaryBrush}"
                            Text="{Binding CreatorName}"
                            TextTrimming="CharacterEllipsis" />
                    </StackPanel>
                    <TextBlock
                        Grid.Column="3"
                        HorizontalAlignment="Right"
                        VerticalAlignment="Center"
                        FontSize="12"
                        Foreground="{ThemeResource TextFillColorSecondaryBrush}"
                        Text="{Binding DurationText}" />
                </Grid>
            </DataTemplate>
            """;
        return (DataTemplate)XamlReader.Load(xaml);
    }

    private sealed record MetadataOption(
        string Label,
        DiscMetadata? Metadata,
        int? Score,
        bool IsRecommended,
        string Reason,
        bool IsRecentlyAdded)
    {
        public static MetadataOption Manual { get; } = new(
            "手入力（候補を使わない）",
            null,
            null,
            false,
            "候補がない場合や補正したい場合に使います。",
            false);

        public string Title => Metadata?.ReleaseTitle ?? "手入力";
        public string Creator => Metadata?.CreatorName ?? "候補を使わず、右側の入力内容で取り込みます";
        public string SourceText => Metadata?.Source ?? "Manual";
        public string ScoreText
        {
            get
            {
                if (Score is null)
                {
                    return "編集";
                }

                if (Metadata is { Source: "MusicBrainz", Tracks.Count: 0 } && Score.Value == 0)
                {
                    return "未採点";
                }

                return $"score {Score.Value}";
            }
        }
        public Visibility RecommendedBadgeVisibility => IsRecommended ? Visibility.Visible : Visibility.Collapsed;
        public Visibility NewBadgeVisibility => IsRecentlyAdded ? Visibility.Visible : Visibility.Collapsed;

        public string DetailText
        {
            get
            {
                if (Metadata is null)
                {
                    return "ワーク、リリース、クリエイターを手入力します。";
                }

                var parts = new List<string>();
                if (!string.IsNullOrWhiteSpace(Metadata.Genre))
                {
                    parts.Add(Metadata.Genre);
                }

                if (Metadata.ReleaseYear is not null)
                {
                    parts.Add(Metadata.ReleaseYear.Value.ToString());
                }

                parts.Add(Metadata.ReleaseKind);
                parts.Add(Metadata.Tracks.Count == 0
                    ? "トラック詳細なし"
                    : $"{Metadata.Tracks.Count} tracks");
                if (Metadata.DiscTotal > 1)
                {
                    parts.Add($"Disc {Metadata.DiscNumber}/{Metadata.DiscTotal}");
                }

                return string.Join(" · ", parts);
            }
        }

        public string ReasonText => Reason;

        public override string ToString() => Label;
    }

    private sealed record ImportTrackPreview(
        int TrackNumber,
        string Title,
        string CreatorName,
        int DurationSeconds)
    {
        public string TrackNumberText => TrackNumber.ToString("00");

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

    private sealed record PendingDeletedRelease(LibraryRelease Release, int Index);

    private sealed record ReleaseDeleteStats(int AssetCount, string LocalFileSizeText);

    private sealed record WorkKindOption(string Value, string Label)
    {
        public override string ToString() => Label;
    }

    private sealed record CreatorRoleOption(string Value, string Label)
    {
        public override string ToString() => Label;
    }

    private sealed record CreatorEditorRow(
        FrameworkElement Container,
        TextBox NameBox,
        IReadOnlyList<CheckBox> RoleChecks);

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
