using System.Collections.ObjectModel;
using System.ComponentModel;
using System.Diagnostics;
using System.Globalization;
using System.IO.Compression;
using System.Numerics;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;
using Audixa.Desktop.Models;
using Audixa.Desktop.Services;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Controls.Primitives;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Markup;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using Windows.ApplicationModel.DataTransfer;
using Windows.Foundation;
using Windows.Graphics.Imaging;
using Windows.Media.Core;
using Windows.Media.Playback;
using Windows.Storage;
using Windows.Storage.Pickers;
using Windows.System;
using Windows.UI;

namespace Audixa.Desktop;

public sealed partial class MainPage : Page
{
    private static readonly JsonSerializerOptions StoreImportJsonOptions = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase,
        WriteIndented = true
    };
    private static readonly Encoding StoreImportTextEncoding = new UTF8Encoding(encoderShouldEmitUTF8Identifier: false);
    private const double TrackTitleLayoutPadding = 8;
    private const double TrackTitleScrollSpeedPixelsPerSecond = 52;
    private const string PlaybackVolumePercentSettingKey = "desktop.playbackVolumePercent";
    private const string PlaybackMutedSettingKey = "desktop.playbackMuted";
    private const int DefaultPlaybackVolumePercent = 100;

    private readonly LibraryStore _libraryStore = new();
    private readonly CdRippingService _cdRippingService = new();
    private readonly MusicBrainzDiscMetadataService _discMetadataService = new();
    private readonly ExternalMetadataSearchService _externalMetadataSearchService = new();
    private readonly CoverArtArchiveService _coverArtService = new();
    private readonly CloudSyncService _cloudSyncService;
    private readonly ObservableCollection<LibraryWork> _works = [];
    private readonly ObservableCollection<LibraryWork> _visibleWorks = [];
    private readonly ObservableCollection<LibraryTrack> _leftTracks = [];
    private readonly ObservableCollection<LibraryTrack> _rightTracks = [];
    private readonly Dictionary<TextBlock, TrackTitleAnimationState> _trackTitleAnimations = [];
    private readonly Dictionary<string, BitmapImage> _coverImageCache = new(StringComparer.OrdinalIgnoreCase);
    private string? _nowPlayingCoverPath;

    private LibraryWork? _SelectedWork;
    private LibraryWork? _NowPlayingWork;
    private LibraryTrack? _nowPlayingTrack;
    private List<LibraryTrack> _playQueue = [];
    private int _playQueueIndex = -1;
    private bool _isSeekingPlayback;
    private bool _isUpdatingPlaybackUi;
    private bool _isUpdatingVolumeUi;
    private int _playbackPersistenceTicks;
    private bool _isImportCdFlowActive;
    private bool _isWorkSelectionMode;
    private bool _isWorkPaneOpen = true;
    private PendingDeletedWork? _PendingDeletedWork;
    private Microsoft.UI.Dispatching.DispatcherQueueTimer? _deleteUndoTimer;
    private Microsoft.UI.Dispatching.DispatcherQueueTimer? _playbackProgressTimer;
    private CancellationTokenSource? _activeImportCancellation;
    private CdRipControl? _activeImportControl;
    private bool _isSyncing;
    private CancellationTokenSource? _activeSyncCancellation;
    private CloudSyncPlan? _activeSyncPlan;
    private CloudSyncProgress? _activeSyncProgress;
    private bool _showStoreWorks;
    private bool _isStoreImporting;
    private int _lastStoreDownloadSplitSkippedCount;
    private StoreImportProgress? _activeStoreImportProgress;
    private TextBlock? _syncProgressDialogSummaryText;
    private TextBlock? _syncProgressDialogCurrentText;
    private TextBlock? _syncProgressDialogDetailText;
    private ProgressBar? _syncProgressDialogProgressBar;
    private TextBlock? _storeImportProgressDialogSummaryText;
    private TextBlock? _storeImportProgressDialogCurrentText;
    private TextBlock? _storeImportProgressDialogDetailText;
    private ProgressBar? _storeImportProgressDialogProgressBar;
    private readonly ObservableCollection<SyncProgressRow> _syncProgressRows = [];
    private readonly ObservableCollection<SyncProgressRow> _storeImportProgressRows = [];
    private TaskCompletionSource<AppDialogResult>? _appDialogCompletion;

    private static readonly IReadOnlyList<WorkKindOption> WorkKindOptions =
    [
        new("music", "音楽"),
        new("spoken_word", "朗読"),
        new("drama", "ドラマ"),
        new("asmr", "ASMR"),
        new("audiobook", "オーディオブック"),
        new("sound_effect", "効果音"),
        new("other", "その他")
    ];

    private static readonly IReadOnlyList<StoreProviderOption> StoreProviderOptions =
    [
        new("dlsite", "DLsite", "https://play.dlsite.com/library"),
        new("dmm", "DMM/FANZA", "https://www.dmm.co.jp/dc/-/mylibrary/")
    ];

    public MainPage()
    {
        AppLog.Info("MainPage constructing");
        InitializeComponent();
        _cloudSyncService = new CloudSyncService(_libraryStore);

        var mediaPlayer = new MediaPlayer();
        mediaPlayer.Volume = LoadPlaybackVolumePercent() / 100d;
        mediaPlayer.IsMuted = LoadPlaybackMuted();
        mediaPlayer.MediaEnded += MediaPlayer_MediaEnded;
        PlayerElement.SetMediaPlayer(mediaPlayer);

        RecentWorksView.ItemsSource = _visibleWorks;
        LeftTrackList.ItemsSource = _leftTracks;
        RightTrackList.ItemsSource = _rightTracks;
        SmartCollectionComboBox.SelectedIndex = 0;
        SortComboBox.SelectedIndex = 0;
        _playbackProgressTimer = DispatcherQueue.CreateTimer();
        _playbackProgressTimer.Interval = TimeSpan.FromSeconds(1);
        _playbackProgressTimer.Tick += PlaybackProgressTimer_Tick;
        _playbackProgressTimer.Start();
        SetWorkPaneOpen(isOpen: true);
        UpdatePlaybackUi();

        Loaded += MainPage_Loaded;
        AppLog.Info("MainPage constructed");
    }

    private async void MainPage_Loaded(object sender, RoutedEventArgs e)
    {
        await RunUiOperationAsync("MainPage loaded", LoadLibraryAsync, showError: true);
    }

    private async Task LoadLibraryAsync()
    {
        await AppLog.OperationAsync("Load library", async () =>
        {
            SetStatus("ライブラリを読み込み中");
            _works.Clear();

            var works = await _libraryStore.LoadAsync();
            foreach (var work in works)
            {
                _works.Add(work);
            }

            AppLog.Info("Library works loaded into UI", LibrarySummaryContext(_works));

            var updatedDurations = await BackfillLocalImportDurationsAsync(_works);
            if (updatedDurations > 0)
            {
                AppLog.Info("Saving duration backfill", new Dictionary<string, object?>
                {
                    ["updatedDurations"] = updatedDurations
                });
                await _libraryStore.SaveAsync(_works);
            }

            ApplyLibraryFilters(selectFirstIfNeeded: true);
            UpdateLibrarySummary();
            SetStatus(updatedDurations > 0 ? "ローカルファイルの再生時間を更新しました" : "待機中");
            AppLog.Info("Library UI ready", LibrarySummaryContext(_works));
        });
    }

    private async Task RunUiOperationAsync(
        string operationName,
        Func<Task> operation,
        IReadOnlyDictionary<string, object?>? context = null,
        bool showError = false)
    {
        try
        {
            await AppLog.OperationAsync(operationName, operation, context);
        }
        catch (Exception ex)
        {
            if (showError)
            {
                await ShowErrorAsync("操作に失敗しました", ex.Message);
            }
        }
    }

    private void LogFireAndForget(Task task, string operationName, IReadOnlyDictionary<string, object?>? context = null)
    {
        _ = ObserveAsync(task);

        async Task ObserveAsync(Task observed)
        {
            try
            {
                await observed;
            }
            catch (Exception ex)
            {
                AppLog.Error($"{operationName} failed", ex, context);
            }
        }
    }

    private static IReadOnlyDictionary<string, object?> LibrarySummaryContext(IEnumerable<LibraryWork> works)
    {
        var workList = works.ToList();
        return new Dictionary<string, object?>
        {
            ["workCount"] = workList.Count,
            ["trackCount"] = workList.Sum(work => work.Tracks.Count),
            ["assetCount"] = workList.Sum(work => work.Assets.Count),
            ["creatorCount"] = workList.Sum(work => work.Creators.Count),
            ["tagCount"] = workList.Sum(work => work.Tags.Count)
        };
    }

    private static IReadOnlyDictionary<string, object?> WorkContext(LibraryWork? work, IReadOnlyDictionary<string, object?>? extra = null)
    {
        var context = extra is null
            ? new Dictionary<string, object?>()
            : new Dictionary<string, object?>(extra);
        if (work is not null)
        {
            context["workId"] = work.Id;
            context["workTitle"] = work.WorkTitle;
            context["workKind"] = work.WorkKind;
            context["trackCount"] = work.Tracks.Count;
            context["assetCount"] = work.Assets.Count;
        }

        return context;
    }

    private static IReadOnlyDictionary<string, object?> TrackContext(LibraryTrack? track, LibraryWork? work = null, IReadOnlyDictionary<string, object?>? extra = null)
    {
        var context = new Dictionary<string, object?>(WorkContext(work, extra));
        if (track is not null)
        {
            context["trackId"] = track.Id;
            context["trackTitle"] = track.Title;
            context["discNumber"] = track.DiscNumber;
            context["trackNumber"] = track.TrackNumber;
            context["assetPath"] = track.AssetPath;
            context["durationSeconds"] = track.DurationSeconds;
            context["playbackPositionSeconds"] = track.PlaybackPositionSeconds;
        }

        return context;
    }

    private void RecentWorksView_ItemClick(object sender, ItemClickEventArgs e)
    {
        if (_isWorkSelectionMode)
        {
            UpdateWorkSelectionToolbar();
            return;
        }

        if (e.ClickedItem is LibraryWork work)
        {
            SelectWork(work);
        }
    }

    private void RecentWorksView_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        UpdateWorkTileSelectionVisuals();
        if (_isWorkSelectionMode)
        {
            UpdateWorkSelectionToolbar();
        }
    }

    private void RecentWorksView_ContainerContentChanging(ListViewBase sender, ContainerContentChangingEventArgs args)
    {
        if (args.ItemContainer is GridViewItem container && args.Item is LibraryWork work)
        {
            UpdateWorkTileSelectionVisual(container, work);
        }
    }

    private void WorkTileCoverImage_Loaded(object sender, RoutedEventArgs e)
    {
        if (sender is Image image && image.DataContext is LibraryWork work)
        {
            RefreshWorkTileCoverImage(image, work);
        }
    }

    private void WorkTileCoverImage_DataContextChanged(FrameworkElement sender, DataContextChangedEventArgs args)
    {
        if (sender is Image image && image.DataContext is LibraryWork work)
        {
            RefreshWorkTileCoverImage(image, work);
        }
    }

    private void RefreshWorkTileCoverImage(Image image, LibraryWork work)
    {
        image.Source = CreateBitmapImage(work.CoverAssetPath);
    }

    private void CloseWorkPaneButton_Click(object sender, RoutedEventArgs e)
    {
        SetWorkPaneOpen(isOpen: false);
    }

    private void SetWorkPaneOpen(bool isOpen)
    {
        _isWorkPaneOpen = isOpen;
        SelectedWorkPane.Visibility = isOpen ? Visibility.Visible : Visibility.Collapsed;
    }

    private async void DeleteWorkMenuItem_Click(object sender, RoutedEventArgs e)
    {
        if (sender is MenuFlyoutItem { Tag: LibraryWork work })
        {
            await RunUiOperationAsync(
                "Delete Work menu",
                () => ConfirmDeleteWorkAsync(work),
                WorkContext(work),
                showError: true);
        }
    }

    private void ToggleWorkSelectionButton_Click(object sender, RoutedEventArgs e)
    {
        if (_isWorkSelectionMode)
        {
            ExitWorkSelectionMode();
        }
        else
        {
            EnterWorkSelectionMode();
        }
    }

    private void CancelWorkSelectionButton_Click(object sender, RoutedEventArgs e)
    {
        ExitWorkSelectionMode();
    }

    private async void MergeSelectedWorksButton_Click(object sender, RoutedEventArgs e)
    {
        var selectedWorks = RecentWorksView.SelectedItems
            .OfType<LibraryWork>()
            .ToList();
        if (selectedWorks.Count < 2)
        {
            await ShowMessageAsync("Workを結合できません", "Workを2件以上選択してください。");
            return;
        }

        await RunUiOperationAsync(
            "Merge selected Works",
            () => ShowMergeSelectedWorksDialogAsync(selectedWorks),
            new Dictionary<string, object?>
            {
                ["workCount"] = selectedWorks.Count,
                ["workIds"] = string.Join(",", selectedWorks.Select(work => work.Id))
            },
            showError: true);
    }

    private void EnterWorkSelectionMode()
    {
        _isWorkSelectionMode = true;
        RecentWorksView.SelectedItem = null;
        RecentWorksView.SelectionMode = ListViewSelectionMode.Multiple;
        SetWorkPaneOpen(isOpen: false);
        UpdateWorkSelectionToolbar();
        UpdateWorkTileSelectionVisuals();
    }

    private void ExitWorkSelectionMode()
    {
        RecentWorksView.SelectionMode = ListViewSelectionMode.Single;
        RecentWorksView.SelectedItem = null;
        _isWorkSelectionMode = false;
        ToggleWorkSelectionButton.Content = "選択";
        MergeSelectedWorksButton.Visibility = Visibility.Collapsed;
        CancelWorkSelectionButton.Visibility = Visibility.Collapsed;
        SelectedWorkCountText.Visibility = Visibility.Collapsed;
        SetWorkPaneOpen(_SelectedWork is not null);
        UpdateWorkTileSelectionVisuals();
    }

    private void UpdateWorkSelectionToolbar()
    {
        if (!_isWorkSelectionMode)
        {
            return;
        }

        var selectedCount = RecentWorksView.SelectedItems.Count;
        ToggleWorkSelectionButton.Content = "選択中";
        MergeSelectedWorksButton.Visibility = Visibility.Visible;
        MergeSelectedWorksButton.IsEnabled = selectedCount >= 2;
        CancelWorkSelectionButton.Visibility = Visibility.Visible;
        SelectedWorkCountText.Text = $"{selectedCount}件選択";
        SelectedWorkCountText.Visibility = Visibility.Visible;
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
            await AppLog.OperationAsync("CD import button", ImportCdAsync);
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
            await AppLog.OperationAsync("Local file import button", ImportLocalFilesAsync);
        }
        finally
        {
            if (sender is Control clickedControl)
            {
                clickedControl.IsEnabled = true;
            }
        }
    }

    private async void StoreImportButton_Click(object sender, RoutedEventArgs e)
    {
        if (_isStoreImporting)
        {
            await RunUiOperationAsync("Show store import progress", ShowStoreImportProgressDialogAsync, showError: true);
            return;
        }

        if (sender is Control control)
        {
            control.IsEnabled = false;
        }

        try
        {
            await AppLog.OperationAsync("Store import dialog", ShowStoreImportDialogAsync);
        }
        catch (Exception ex)
        {
            AppLog.Error("Store import failed", ex);
            SetStatus("DMM/DLsite連携に失敗しました");
            await ShowErrorAsync("DMM/DLsite連携に失敗しました", ex.Message);
        }
        finally
        {
            if (sender is Control clickedControl)
            {
                clickedControl.IsEnabled = true;
            }
        }
    }

    private async Task ShowStoreImportDialogAsync()
    {
        var providerOptions = StoreProviderOptions;
        var selectedProvider = providerOptions[0];
        var modeOptions = new[]
        {
            new StoreImportModeOption("候補更新・取り込み", "ストア購入履歴とカバーだけ更新します。音声ファイルはダウンロードしません。", RefreshCandidates: true, DownloadAudio: false),
            new StoreImportModeOption("ダウンロードして取り込み", "候補更新後、未取得の音声ファイルもダウンロードしてTrack化します。", RefreshCandidates: true, DownloadAudio: true),
            new StoreImportModeOption("取り込みのみ", "既存の候補JSONとダウンロード済みファイルだけをライブラリへ反映します。", RefreshCandidates: false, DownloadAudio: false)
        };
        var selectedMode = modeOptions[0];
        var exportPath = FindStoreExportPath(selectedProvider);
        var downloadsRoot = FindStoreDownloadsRoot(selectedProvider);
        var exportedCount = TryReadDlsiteAudioExportCount(exportPath);
        var downloadedCount = CountDownloadedDlsiteWorks(downloadsRoot);

        var content = new Grid
        {
            RowSpacing = 12
        };
        content.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        content.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        content.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        content.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        content.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });

        var providerBox = new ComboBox
        {
            Header = "ストア",
            ItemsSource = providerOptions,
            SelectedItem = selectedProvider,
            HorizontalAlignment = HorizontalAlignment.Stretch
        };
        content.Children.Add(providerBox);

        var modeBox = new ComboBox
        {
            Header = "処理",
            ItemsSource = modeOptions,
            SelectedItem = selectedMode,
            HorizontalAlignment = HorizontalAlignment.Stretch
        };
        Grid.SetRow(modeBox, 1);
        content.Children.Add(modeBox);

        var summary = new TextBlock
        {
            Text = $"候補 {FormatCount(exportedCount)} / ダウンロード済み {downloadedCount} 件",
            TextWrapping = TextWrapping.WrapWholeWords
        };
        Grid.SetRow(summary, 2);
        content.Children.Add(summary);

        var limitBox = new TextBox
        {
            Header = "今回の最大ダウンロード件数",
            PlaceholderText = "空欄なら未取得分をすべて処理",
            InputScope = new InputScope
            {
                Names =
                {
                    new InputScopeName(InputScopeNameValue.Number)
                }
            }
        };
        Grid.SetRow(limitBox, 3);
        content.Children.Add(limitBox);

        var forceCheckBox = new CheckBox
        {
            Content = "既存のダウンロードも再取得する",
            IsChecked = false
        };
        Grid.SetRow(forceCheckBox, 4);
        content.Children.Add(forceCheckBox);

        void UpdateDownloadControls()
        {
            limitBox.IsEnabled = selectedMode.DownloadAudio;
            forceCheckBox.IsEnabled = selectedMode.DownloadAudio;
        }

        providerBox.SelectionChanged += (_, _) =>
        {
            if (providerBox.SelectedItem is not StoreProviderOption provider)
            {
                return;
            }

            selectedProvider = provider;
            summary.Text = $"候補 {FormatCount(TryReadDlsiteAudioExportCount(FindStoreExportPath(provider)))} / ダウンロード済み {CountDownloadedDlsiteWorks(FindStoreDownloadsRoot(provider))} 件";
        };
        modeBox.SelectionChanged += (_, _) =>
        {
            if (modeBox.SelectedItem is StoreImportModeOption mode)
            {
                selectedMode = mode;
                UpdateDownloadControls();
            }
        };
        UpdateDownloadControls();

        var result = await ShowAppDialogAsync(
            "DMM/DLsite連携",
            content,
            "実行",
            "",
            "キャンセル",
            620);
        if (result == AppDialogResult.Close)
        {
            SetStatus("DMM/DLsite連携をキャンセルしました");
            return;
        }

        if (result == AppDialogResult.Primary)
        {
            var limit = selectedMode.DownloadAudio ? ParsePositiveInt(limitBox.Text) : null;
            await RunStoreImportWorkflowAsync(
                selectedProvider,
                selectedMode.RefreshCandidates,
                selectedMode.DownloadAudio,
                limit,
                selectedMode.DownloadAudio && forceCheckBox.IsChecked == true);
        }
    }

    private async void SyncButton_Click(object sender, RoutedEventArgs e)
    {
        if (_isSyncing)
        {
            await RunUiOperationAsync("Show sync progress", ShowSyncProgressDialogAsync, showError: true);
            return;
        }

        try
        {
            var plan = await _cloudSyncService.CreatePlanAsync(_works.ToList());
            AppLog.Info("Sync plan created", new Dictionary<string, object?>
            {
                ["workCount"] = plan.Works.Count,
                ["blockedWorkCount"] = plan.BlockedWorks.Count,
                ["deletedWorkCount"] = plan.DeletedWorks.Count,
                ["cleanupLegacyDriveLayout"] = plan.CleanupLegacyDriveLayout,
                ["totalItems"] = plan.TotalItems
            });
            var dialogResult = await ShowSyncPlanDialogAsync(plan);
            if (dialogResult != AppDialogResult.Primary)
            {
                SetStatus(plan.TotalItems == 0 ? "同期対象はありません" : "同期をキャンセルしました");
                return;
            }

            using var syncCancellation = new CancellationTokenSource();
            _activeSyncCancellation = syncCancellation;
            _isSyncing = true;
            _activeSyncPlan = plan;
            UpdateSyncProgress(new CloudSyncProgress(0, 0, plan.TotalItems, "準備", "", "同期を開始しています"));
            var progress = new InlineProgress<CloudSyncProgress>(UpdateSyncProgress);
            SetStatus("同期を開始しています");
            await _cloudSyncService.SyncAsync(
                plan,
                progress,
                async (_, cancellationToken) => await _libraryStore.SaveAsync(_works, cancellationToken),
                syncCancellation.Token);
            await _libraryStore.SaveAsync(_works, syncCancellation.Token);
            AppLog.Info("Sync completed", new Dictionary<string, object?>
            {
                ["totalItems"] = plan.TotalItems
            });
            SetStatus("同期完了");
        }
        catch (OperationCanceledException)
        {
            AppLog.Warn("Sync canceled");
            HideSyncProgressDialog();
            SetStatus("同期を中断しました。次回は保存済みの進捗から再開します。");
        }
        catch (Exception ex)
        {
            AppLog.Error("Sync failed", ex);
            HideSyncProgressDialog();
            SetStatus("同期に失敗しました");
            await ShowErrorAsync("同期に失敗しました", ex.Message);
        }
        finally
        {
            _isSyncing = false;
            _activeSyncCancellation?.Dispose();
            _activeSyncCancellation = null;
            _activeSyncPlan = null;
            _activeSyncProgress = null;
        }
    }

    private async void GoogleAccountButton_Click(object sender, RoutedEventArgs e)
    {
        await RunUiOperationAsync("Google Drive account dialog", ShowGoogleDriveAccountDialogAsync, showError: true);
    }

    private async Task ImportLocalFilesAsync()
    {
        using var operation = AppLog.Operation("Import local files");
        var choiceDialog = new ContentDialog
        {
            XamlRoot = XamlRoot,
            Title = "ファイルを取り込む",
            Content = "フォルダまたはZIPからワークを作成します。",
            PrimaryButtonText = "フォルダを選択",
            SecondaryButtonText = "ZIPを選択",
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
                AppLog.Info("Local folder import canceled before selection");
                return;
            }

            sourcePath = folder.Path;
            sourceName = folder.Name;
            AppLog.Info("Local folder selected", new Dictionary<string, object?>
            {
                ["sourcePath"] = sourcePath,
                ["sourceName"] = sourceName
            });
        }
        else
        {
            var picker = new FileOpenPicker();
            picker.FileTypeFilter.Add(".zip");
            InitializePicker(picker);
            var file = await picker.PickSingleFileAsync();
            if (file is null)
            {
                AppLog.Info("Local ZIP import canceled before selection");
                return;
            }

            tempExtractPath = Path.Combine(Path.GetTempPath(), "Audixa", "zip-import", Guid.NewGuid().ToString("n"));
            Directory.CreateDirectory(tempExtractPath);
            AppLog.Info("Extracting local ZIP import", new Dictionary<string, object?>
            {
                ["zipPath"] = file.Path,
                ["tempExtractPath"] = tempExtractPath
            });
            System.IO.Compression.ZipFile.ExtractToDirectory(file.Path, tempExtractPath);
            sourcePath = tempExtractPath;
            sourceName = Path.GetFileNameWithoutExtension(file.Name);
        }

        try
        {
            var importPlan = CreateLocalFileImportPlan(sourcePath, sourceName);
            AppLog.Info("Local import plan created", new Dictionary<string, object?>
            {
                ["sourcePath"] = importPlan.SourcePath,
                ["sourceName"] = importPlan.SourceName,
                ["audioFileCount"] = importPlan.AudioFiles.Count,
                ["companionFileCount"] = importPlan.CompanionFiles.Count
            });
            if (choice == ContentDialogResult.Primary && !await ShowLocalFileImportPreviewAsync(importPlan))
            {
                AppLog.Info("Local file import canceled at preview", new Dictionary<string, object?>
                {
                    ["sourcePath"] = importPlan.SourcePath,
                    ["audioFileCount"] = importPlan.AudioFiles.Count
                });
                SetStatus("ローカルファイル取り込みをキャンセルしました");
                return;
            }

            var imported = await CreateWorkFromLocalImportPlanAsync(importPlan);
            _works.Insert(0, imported);
            await _libraryStore.SaveAsync(_works);
            ApplyLibraryFilters(selectFirstIfNeeded: false);
            UpdateLibrarySummary();
            SelectWork(imported);
            AppLog.Info("Local files imported", WorkContext(imported));
            SetStatus("ローカルファイルを取り込みました");
        }
        catch (Exception ex)
        {
            AppLog.Error("Local file import failed", ex, new Dictionary<string, object?>
            {
                ["sourcePath"] = sourcePath,
                ["sourceName"] = sourceName,
                ["tempExtractPath"] = tempExtractPath
            });
            await ShowErrorAsync("ローカルファイルを取り込めませんでした", ex.Message);
        }
        finally
        {
            if (tempExtractPath is not null && Directory.Exists(tempExtractPath))
            {
                try
                {
                    Directory.Delete(tempExtractPath, recursive: true);
                    AppLog.Info("Deleted local import temp directory", new Dictionary<string, object?>
                    {
                        ["tempExtractPath"] = tempExtractPath
                    });
                }
                catch (Exception ex)
                {
                    AppLog.Warn("Failed to delete local import temp directory", ex, new Dictionary<string, object?>
                    {
                        ["tempExtractPath"] = tempExtractPath
                    });
                }
            }
        }
    }

    private static LocalFileImportPlan CreateLocalFileImportPlan(string sourcePath, string sourceName)
    {
        var files = Directory.EnumerateFiles(sourcePath, "*", SearchOption.AllDirectories)
            .OrderBy(path => path, StringComparer.CurrentCultureIgnoreCase)
            .ToList();
        var audioFiles = LocalFileImportPlanner.CreateTrackPlan(sourcePath, files.Where(IsImportableAudioFile));
        if (audioFiles.Count == 0)
        {
            throw new InvalidOperationException("取り込み可能な音声ファイルが見つかりませんでした。");
        }

        var audioFilePaths = audioFiles.Select(file => file.Path).ToHashSet(StringComparer.OrdinalIgnoreCase);
        var companionFiles = files
            .Where(file => !audioFilePaths.Contains(file))
            .Where(IsImportableCompanionAsset)
            .ToList();

        return new LocalFileImportPlan(sourcePath, sourceName, audioFiles, companionFiles);
    }

    private async Task RunStoreImportWorkflowAsync(
        StoreProviderOption provider,
        bool refreshCandidates,
        bool downloadAudio,
        int? limit,
        bool force)
    {
        using var operation = AppLog.Operation("Store import workflow", new Dictionary<string, object?>
        {
            ["provider"] = provider.Id,
            ["refreshCandidates"] = refreshCandidates,
            ["downloadAudio"] = downloadAudio,
            ["limit"] = limit,
            ["force"] = force
        });
        _isStoreImporting = true;
        _lastStoreDownloadSplitSkippedCount = 0;
        var totalSteps = (refreshCandidates ? 1 : 0) + (downloadAudio ? 1 : 0) + 3;
        try
        {
            InitializeStoreImportProgress(provider, totalSteps, refreshCandidates, downloadAudio);
            var stepNumber = 1;
            if (refreshCandidates)
            {
                await RefreshStoreAudioExportAsync(provider, stepNumber);
                stepNumber++;
            }

            StoreDownloadBatch? downloadBatch = null;
            if (downloadAudio)
            {
                downloadBatch = await DownloadStoreAudioAsync(provider, stepNumber, limit, force);
                stepNumber++;
            }

            await ImportStoreAudioExportAsync(
                provider,
                showResultDialog: true,
                firstStepNumber: stepNumber,
                targetExternalWorkIds: downloadBatch?.DownloadedExternalWorkIds,
                resetExistingTracks: downloadAudio && force);
        }
        finally
        {
            _isStoreImporting = false;
        }
    }

    private async Task RefreshStoreAudioExportAsync(StoreProviderOption provider, int stepNumber)
    {
        using var operation = AppLog.Operation("Refresh store audio export", new Dictionary<string, object?>
        {
            ["provider"] = provider.Id,
            ["stepNumber"] = stepNumber
        });
        var repositoryRoot = FindRepositoryRoot();
        if (repositoryRoot is null)
        {
            throw new InvalidOperationException("Repository root could not be found from the running desktop app.");
        }

        UpdateStoreImportProgress(new StoreImportProgress(stepNumber, Math.Max(0, stepNumber - 1), _activeStoreImportProgress?.TotalItems ?? 4, "候補更新", provider.Label, $"{provider.Label}音声候補を更新中")
        {
            BadgeText = "..."
        });
        SetStatus($"{provider.Label}音声候補を更新中");
        var exportResult = await RunStoreBrowserCommandAsync(repositoryRoot, provider, "export-audio", limit: null, force: false, QueueStoreBrowserProgress);
        if (exportResult.ExitCode != 0)
        {
            AppLog.Error("Store audio export command failed", null, new Dictionary<string, object?>
            {
                ["provider"] = provider.Id,
                ["exitCode"] = exportResult.ExitCode,
                ["output"] = exportResult.GetDisplayOutput()
            });
            throw new InvalidOperationException($"{provider.Label}音声候補の更新に失敗しました。\n{exportResult.GetDisplayOutput()}");
        }
    }

    private async Task<StoreDownloadBatch> DownloadStoreAudioAsync(StoreProviderOption provider, int stepNumber, int? limit, bool force)
    {
        using var operation = AppLog.Operation("Download store audio", new Dictionary<string, object?>
        {
            ["provider"] = provider.Id,
            ["stepNumber"] = stepNumber,
            ["limit"] = limit,
            ["force"] = force
        });
        var repositoryRoot = FindRepositoryRoot();
        if (repositoryRoot is null)
        {
            throw new InvalidOperationException("Repository root could not be found from the running desktop app.");
        }

        UpdateStoreImportProgress(new StoreImportProgress(stepNumber, Math.Max(0, stepNumber - 1), _activeStoreImportProgress?.TotalItems ?? 5, "ダウンロード", provider.Label, limit is null
            ? $"{provider.Label}音声をダウンロード中"
            : $"{provider.Label}音声をダウンロード中: 最大 {limit.Value} 件")
        {
            BadgeText = "..."
        });
        SetStatus(limit is null
            ? $"{provider.Label}音声をダウンロード中"
            : $"{provider.Label}音声をダウンロード中: 最大 {limit.Value} 件");
        await WriteRegisteredStoreWorkIdsAsync(provider);
        var downloadResult = await RunStoreBrowserCommandAsync(repositoryRoot, provider, "download-audio", limit, force, QueueStoreBrowserProgress);
        if (downloadResult.ExitCode != 0)
        {
            AppLog.Error("Store audio download command failed", null, new Dictionary<string, object?>
            {
                ["provider"] = provider.Id,
                ["exitCode"] = downloadResult.ExitCode,
                ["output"] = downloadResult.GetDisplayOutput()
            });
            throw new InvalidOperationException($"{provider.Label}音声のダウンロードに失敗しました。\n{downloadResult.GetDisplayOutput()}");
        }

        _lastStoreDownloadSplitSkippedCount = CountStoreDownloadManifestResults(provider, "split_download_page");
        if (_lastStoreDownloadSplitSkippedCount > 0)
        {
            UpdateStoreImportProgress(new StoreImportProgress(stepNumber, stepNumber, _activeStoreImportProgress?.TotalItems ?? 5, "ダウンロード", provider.Label, $"分割ダウンロード {_lastStoreDownloadSplitSkippedCount} 件をスキップしました")
            {
                BadgeText = "完了"
            });
        }

        var batch = ReadLatestStoreDownloadBatch(provider);
        AppLog.Info("Store audio download batch read", new Dictionary<string, object?>
        {
            ["provider"] = provider.Id,
            ["attempted"] = batch.Attempted,
            ["downloadedCount"] = batch.DownloadedExternalWorkIds.Count,
            ["splitSkippedCount"] = _lastStoreDownloadSplitSkippedCount
        });
        return batch;
    }

    private async Task ImportStoreAudioExportAsync(
        StoreProviderOption provider,
        bool showResultDialog,
        int firstStepNumber,
        IReadOnlySet<string>? targetExternalWorkIds = null,
        bool resetExistingTracks = false)
    {
        using var operation = AppLog.Operation("Import store audio export", new Dictionary<string, object?>
        {
            ["provider"] = provider.Id,
            ["showResultDialog"] = showResultDialog,
            ["firstStepNumber"] = firstStepNumber,
            ["targetExternalWorkIdCount"] = targetExternalWorkIds?.Count,
            ["resetExistingTracks"] = resetExistingTracks
        });
        var exportPath = FindStoreExportPath(provider);
        if (exportPath is null || !File.Exists(exportPath))
        {
            if (showResultDialog)
            {
                await ShowMessageAsync(
                    $"{provider.Label}音声候補がありません",
                    "候補更新を実行してから取り込んでください。");
            }

            return;
        }

        try
        {
            var totalSteps = _activeStoreImportProgress?.TotalItems ?? 3;
            var importStep = firstStepNumber;
            var coverStep = firstStepNumber + 1;
            var attachStep = firstStepNumber + 2;
            UpdateStoreImportProgress(new StoreImportProgress(importStep, Math.Max(0, importStep - 1), totalSteps, "取り込み", provider.Label, $"{provider.Label}音声候補を読み込み中")
            {
                BadgeText = "..."
            });
            SetStatus($"{provider.Label}音声候補を読み込み中");
            var json = await File.ReadAllTextAsync(exportPath);
            var metadataWorks = DlsiteAudioExportParser.Parse(json);
            AppLog.Info("Store audio export parsed", new Dictionary<string, object?>
            {
                ["provider"] = provider.Id,
                ["exportPath"] = exportPath,
                ["metadataWorkCount"] = metadataWorks.Count,
                ["targetExternalWorkIdCount"] = targetExternalWorkIds?.Count
            });
            if (targetExternalWorkIds is not null)
            {
                metadataWorks = metadataWorks
                    .Where(metadata => targetExternalWorkIds.Contains(metadata.ExternalWorkId))
                    .ToList();
                AppLog.Info("Store audio export filtered", new Dictionary<string, object?>
                {
                    ["provider"] = provider.Id,
                    ["metadataWorkCount"] = metadataWorks.Count
                });
            }

            if (metadataWorks.Count == 0)
            {
                if (showResultDialog)
                {
                    await ShowMessageAsync(
                        $"{provider.Label}音声候補がありません",
                        targetExternalWorkIds is null
                            ? "音声として取り込める候補は見つかりませんでした。"
                            : "今回ダウンロード完了した候補はありませんでした。");
                }

                SetStatus("待機中");
                return;
            }

            var existingIds = _works
                .Select(work => work.Id)
                .ToHashSet(StringComparer.OrdinalIgnoreCase);
            var worksById = _works.ToDictionary(work => work.Id, StringComparer.OrdinalIgnoreCase);
            var importedAt = DateTimeOffset.Now;
            var added = new List<LibraryWork>();
            for (var index = 0; index < metadataWorks.Count; index++)
            {
                var metadata = metadataWorks[index];
                UpdateStoreImportProgress(new StoreImportProgress(importStep, Math.Max(0, importStep - 1), totalSteps, "取り込み", metadata.ExternalWorkId, $"{index + 1}/{metadataWorks.Count} 件目を確認中")
                {
                    BadgeText = $"{index + 1}/{metadataWorks.Count}"
                });
                var workId = DlsiteAudioExportParser.CreateLibraryWorkId(metadata.SourceKind, metadata.ExternalWorkId);
                if (existingIds.Contains(workId))
                {
                    continue;
                }

                var work = DlsiteAudioExportParser.ToLibraryWork(metadata, importedAt);
                added.Add(work);
                worksById[work.Id] = work;
                existingIds.Add(work.Id);
            }

            foreach (var work in added.AsEnumerable().Reverse())
            {
                _works.Insert(0, work);
            }

            if (added.Count > 0)
            {
                await _libraryStore.SaveAsync(_works);
                ApplyLibraryFilters(selectFirstIfNeeded: false);
                UpdateLibrarySummary();
                SelectWork(added[0]);
            }

            var skipped = metadataWorks.Count - added.Count;
            UpdateStoreImportProgress(new StoreImportProgress(coverStep, Math.Max(0, coverStep - 1), totalSteps, "カバー", provider.Label, "カバー画像を保存中")
            {
                BadgeText = $"0/{metadataWorks.Count}"
            });
            var coversAdded = await AttachStoreCoverImagesAsync(metadataWorks, worksById);
            if (coversAdded > 0)
            {
                await _libraryStore.SaveAsync(_works);
                ApplyLibraryFilters(selectFirstIfNeeded: false);
                UpdateLibrarySummary();
                if (_SelectedWork is not null)
                {
                    SelectWork(_SelectedWork);
                }
            }

            UpdateStoreImportProgress(new StoreImportProgress(attachStep, Math.Max(0, attachStep - 1), totalSteps, "Track紐づけ", provider.Label, "ダウンロード済み音声をTrackに紐づけ中")
            {
                BadgeText = $"0/{metadataWorks.Count}"
            });
            var attachResult = await AttachStoreDownloadedAudioAsync(provider, metadataWorks, worksById, resetExistingTracks);
            var cleanupResult = StoreArchiveCleanupResult.Empty;
            if (attachResult.WorksUpdated > 0)
            {
                await _libraryStore.SaveAsync(_works);
                ApplyLibraryFilters(selectFirstIfNeeded: false);
                UpdateLibrarySummary();
                if (_SelectedWork is not null)
                {
                    SelectWork(_SelectedWork);
                }
            }

            if (attachResult.ArchiveCleanupTargets.Count > 0)
            {
                cleanupResult = CleanupImportedStoreArchives(provider, attachResult.ArchiveCleanupTargets);
            }

            CopyStoreTrackImportDiagnosticsToClipboard(provider, metadataWorks.Count, attachResult, cleanupResult);
            AppLog.Info("Store audio export import completed", new Dictionary<string, object?>
            {
                ["provider"] = provider.Id,
                ["addedWorkCount"] = added.Count,
                ["skippedWorkCount"] = skipped,
                ["coversAdded"] = coversAdded,
                ["worksUpdated"] = attachResult.WorksUpdated,
                ["tracksAdded"] = attachResult.TracksAdded,
                ["missingDownloads"] = attachResult.MissingDownloads,
                ["unsupportedDownloads"] = attachResult.UnsupportedDownloads,
                ["duplicateAudioSkipped"] = attachResult.DuplicateAudioSkipped,
                ["alreadyRegisteredDownloads"] = attachResult.AlreadyRegisteredDownloads,
                ["removedArchiveCount"] = cleanupResult.RemovedArchiveCount,
                ["failedArchiveRemovalCount"] = cleanupResult.FailedRemovalCount
            });

            UpdateStoreImportProgress(new StoreImportProgress(totalSteps, totalSteps, totalSteps, "完了", provider.Label, $"追加 {added.Count} 件 / 既存 {skipped} 件 / カバー {coversAdded} 件 / Track追加 {attachResult.TracksAdded} 件")
            {
                BadgeText = "完了"
            });
            var cleanupSummary = cleanupResult.RemovedArchiveCount > 0
                ? $" / ZIP削除 {cleanupResult.RemovedArchiveCount} 件"
                : "";
            SetStatus($"{provider.Label}音声候補を取り込みました: 追加 {added.Count} 件 / 既存 {skipped} 件 / カバー {coversAdded} 件 / Track追加 {attachResult.TracksAdded} 件{cleanupSummary}");
            if (showResultDialog)
            {
                var splitMessage = _lastStoreDownloadSplitSkippedCount > 0
                    ? $" / 分割DLスキップ {_lastStoreDownloadSplitSkippedCount} 件"
                    : "";
                var cleanupMessage = cleanupResult.RemovedArchiveCount > 0
                    ? $" / 取り込み済みZIP削除 {cleanupResult.RemovedArchiveCount} 件 ({FormatByteSize(cleanupResult.RemovedArchiveBytes)})"
                    : "";
                var duplicateMessage = attachResult.DuplicateAudioSkipped > 0
                    ? $" / 重複音声スキップ {attachResult.DuplicateAudioSkipped} 件"
                    : "";
                var registeredMessage = attachResult.AlreadyRegisteredDownloads > 0
                    ? $" / 登録済み {attachResult.AlreadyRegisteredDownloads} 件"
                    : "";
                var cleanupErrorMessage = cleanupResult.FailedRemovalCount > 0
                    ? $" / ZIP削除失敗 {cleanupResult.FailedRemovalCount} 件"
                    : "";
                await ShowMessageAsync(
                    $"{provider.Label}音声候補を取り込みました",
                    $"追加 {added.Count} 件 / 既存 {skipped} 件 / カバー {coversAdded} 件 / Track追加 {attachResult.TracksAdded} 件{registeredMessage}{duplicateMessage}{cleanupMessage}{cleanupErrorMessage}{splitMessage}。ダウンロード未実行、分割ダウンロード、または未対応形式の候補は後から同じボタンで再取り込みできます。");
            }
        }
        catch (Exception ex)
        {
            AppLog.Error("Store audio export import failed", ex, new Dictionary<string, object?>
            {
                ["provider"] = provider.Id,
                ["exportPath"] = exportPath,
                ["showResultDialog"] = showResultDialog
            });
            SetStatus($"{provider.Label}音声候補を取り込めませんでした");
            if (showResultDialog)
            {
                await ShowErrorAsync($"{provider.Label}音声候補を取り込めませんでした", ex.Message);
            }
            else
            {
                throw;
            }
        }
    }

    private async Task<int> AttachStoreCoverImagesAsync(
        IReadOnlyList<StoreWorkMetadata> metadataWorks,
        IReadOnlyDictionary<string, LibraryWork> worksById)
    {
        var candidates = metadataWorks
            .Select((metadata, index) => new { Metadata = metadata, Index = index })
            .Where(item => item.Metadata.CoverImageUri is not null)
            .Select(item =>
            {
                var workId = DlsiteAudioExportParser.CreateLibraryWorkId(item.Metadata.SourceKind, item.Metadata.ExternalWorkId);
                return worksById.TryGetValue(workId, out var work) && ShouldRefreshStoreCover(work.CoverAssetPath)
                    ? new StoreCoverDownloadCandidate(item.Index, item.Metadata, work)
                    : null;
            })
            .Where(candidate => candidate is not null)
            .Select(candidate => candidate!)
            .ToList();
        if (candidates.Count == 0)
        {
            return 0;
        }

        using var httpClient = new HttpClient
        {
            Timeout = TimeSpan.FromSeconds(12)
        };
        httpClient.DefaultRequestHeaders.UserAgent.ParseAdd("Audixa/0.1");
        using var semaphore = new SemaphoreSlim(4);
        var completed = 0;
        var results = new List<StoreCoverDownloadResult>();
        var resultsLock = new object();
        void QueueCoverProgress(StoreImportProgress progress)
        {
            if (DispatcherQueue.HasThreadAccess)
            {
                UpdateStoreImportProgress(progress);
                return;
            }

            DispatcherQueue.TryEnqueue(() => UpdateStoreImportProgress(progress));
        }

        await Task.WhenAll(candidates.Select(async candidate =>
        {
            await semaphore.WaitAsync();
            try
            {
                QueueCoverProgress(new StoreImportProgress(
                    _activeStoreImportProgress?.CurrentItemNumber ?? 1,
                    Math.Max(0, (_activeStoreImportProgress?.CurrentItemNumber ?? 1) - 1),
                    _activeStoreImportProgress?.TotalItems ?? 1,
                    "カバー",
                    candidate.Metadata.ExternalWorkId,
                    $"{Math.Min(candidates.Count, completed + 1)}/{candidates.Count} 件目のカバー画像を取得中")
                {
                    BadgeText = $"{Math.Min(candidates.Count, completed + 1)}/{candidates.Count}"
                });

                using var response = await httpClient.GetAsync(candidate.Metadata.CoverImageUri, HttpCompletionOption.ResponseHeadersRead);
                if (!response.IsSuccessStatusCode)
                {
                    return;
                }

                var workDirectory = _libraryStore.CreateWorkDirectory(candidate.Work.Id);
                var coverDirectory = Path.Combine(workDirectory, "cover_image");
                Directory.CreateDirectory(coverDirectory);
                var extension = GetImageExtension(response.Content.Headers.ContentType?.MediaType, candidate.Metadata.CoverImageUri!);
                var coverPath = Path.Combine(coverDirectory, $"001-cover{extension}");
                await using (var output = File.Create(coverPath))
                {
                    await response.Content.CopyToAsync(output);
                }

                lock (resultsLock)
                {
                    results.Add(new StoreCoverDownloadResult(candidate.Index, candidate.Work, coverPath));
                }
            }
            catch (Exception ex)
            {
                AppLog.Warn("Store cover download skipped after failure", ex, new Dictionary<string, object?>
                {
                    ["sourceKind"] = candidate.Metadata.SourceKind,
                    ["externalWorkId"] = candidate.Metadata.ExternalWorkId,
                    ["workId"] = candidate.Work.Id,
                    ["coverImageUri"] = candidate.Metadata.CoverImageUri
                });
                // Store cover art is enrichment data. A missing image should not fail audio import.
            }
            finally
            {
                var currentCompleted = Interlocked.Increment(ref completed);
                QueueCoverProgress(new StoreImportProgress(
                    _activeStoreImportProgress?.CurrentItemNumber ?? 1,
                    Math.Max(0, (_activeStoreImportProgress?.CurrentItemNumber ?? 1) - 1),
                    _activeStoreImportProgress?.TotalItems ?? 1,
                    "カバー",
                    candidate.Metadata.ExternalWorkId,
                    $"{currentCompleted}/{candidates.Count} 件目のカバー画像を取得済み")
                {
                    BadgeText = $"{currentCompleted}/{candidates.Count}"
                });
                semaphore.Release();
            }
        }));

        var added = 0;
        var lastListRefresh = Stopwatch.StartNew();
        foreach (var result in results.OrderBy(result => result.Index))
        {
            var asset = LocalAssetFactory.Create(result.Work, result.CoverPath, "cover_image", 1);
            if (!result.Work.Assets.Any(existing => string.Equals(existing.Path, result.CoverPath, StringComparison.OrdinalIgnoreCase)))
            {
                result.Work.Assets.Add(asset);
            }

            ClearCachedCoverImage(result.Work.CoverAssetPath);
            result.Work.CoverAssetPath = result.CoverPath;
            ClearCachedCoverImage(result.Work.CoverAssetPath);
            added++;
            RefreshStoreCoverDisplay(result.Work, refreshList: added <= 3 || lastListRefresh.Elapsed >= TimeSpan.FromMilliseconds(750));
            if (lastListRefresh.Elapsed >= TimeSpan.FromMilliseconds(750))
            {
                lastListRefresh.Restart();
            }

            await Task.Yield();
        }

        if (added > 0)
        {
            RefreshRecentWorkBindings();
        }

        return added;
    }

    private static bool ShouldRefreshStoreCover(string? coverAssetPath)
    {
        return string.IsNullOrWhiteSpace(coverAssetPath) || !File.Exists(coverAssetPath);
    }

    private async Task<DlsiteDownloadAttachResult> AttachStoreDownloadedAudioAsync(
        StoreProviderOption provider,
        IReadOnlyList<StoreWorkMetadata> metadataWorks,
        IReadOnlyDictionary<string, LibraryWork> worksById,
        bool resetExistingTracks)
    {
        var downloadsRoot = FindStoreDownloadsRoot(provider);
        if (downloadsRoot is null || !Directory.Exists(downloadsRoot))
        {
            return new DlsiteDownloadAttachResult(0, 0, metadataWorks.Count, 0, 0, 0, [], []);
        }

        var worksUpdated = 0;
        var tracksAdded = 0;
        var noDownload = 0;
        var unsupported = 0;
        var duplicateAudioSkipped = 0;
        var alreadyRegisteredDownloads = 0;
        var cleanupTargets = new List<StoreArchiveCleanupTarget>();
        var diagnostics = new List<StoreTrackImportDiagnosticItem>();

        for (var metadataIndex = 0; metadataIndex < metadataWorks.Count; metadataIndex++)
        {
            var itemStopwatch = Stopwatch.StartNew();
            var metadata = metadataWorks[metadataIndex];
            UpdateStoreImportProgress(new StoreImportProgress(
                _activeStoreImportProgress?.CurrentItemNumber ?? 1,
                Math.Max(0, (_activeStoreImportProgress?.CurrentItemNumber ?? 1) - 1),
                _activeStoreImportProgress?.TotalItems ?? 1,
                "Track紐づけ",
                metadata.ExternalWorkId,
                $"{metadataIndex + 1}/{metadataWorks.Count} 件目を確認中")
            {
                BadgeText = $"{metadataIndex + 1}/{metadataWorks.Count}"
            });
            var workId = DlsiteAudioExportParser.CreateLibraryWorkId(metadata.SourceKind, metadata.ExternalWorkId);
            if (!worksById.TryGetValue(workId, out var work))
            {
                itemStopwatch.Stop();
                diagnostics.Add(StoreTrackImportDiagnosticItem.Skipped(metadata, workId, "work_missing", itemStopwatch.ElapsedMilliseconds));
                continue;
            }

            var downloadDirectory = Path.Combine(downloadsRoot, metadata.ExternalWorkId);
            if (!Directory.Exists(downloadDirectory))
            {
                if (HasUsableStoreTracks(work))
                {
                    itemStopwatch.Stop();
                    diagnostics.Add(StoreTrackImportDiagnosticItem.Skipped(metadata, work.Id, "tracks_already_registered", itemStopwatch.ElapsedMilliseconds));
                    continue;
                }

                noDownload++;
                itemStopwatch.Stop();
                diagnostics.Add(StoreTrackImportDiagnosticItem.Skipped(metadata, work.Id, "download_directory_missing", itemStopwatch.ElapsedMilliseconds));
                continue;
            }

            var listFilesStopwatch = Stopwatch.StartNew();
            var completedFiles = Directory.EnumerateFiles(downloadDirectory, "*", SearchOption.TopDirectoryOnly)
                .Where(file => !file.EndsWith(".crdownload", StringComparison.OrdinalIgnoreCase))
                .Where(file => IsImportableAudioFile(file) || Path.GetExtension(file).Equals(".zip", StringComparison.OrdinalIgnoreCase))
                .OrderBy(file => file, StringComparer.CurrentCultureIgnoreCase)
                .ToList();
            listFilesStopwatch.Stop();
            if (completedFiles.Count == 0)
            {
                if (HasUsableStoreTracks(work))
                {
                    itemStopwatch.Stop();
                    diagnostics.Add(StoreTrackImportDiagnosticItem.Skipped(metadata, work.Id, "tracks_already_registered", itemStopwatch.ElapsedMilliseconds) with
                    {
                        ListDownloadFilesMs = listFilesStopwatch.ElapsedMilliseconds
                    });
                    continue;
                }

                noDownload++;
                itemStopwatch.Stop();
                diagnostics.Add(StoreTrackImportDiagnosticItem.Skipped(metadata, work.Id, "completed_audio_or_zip_missing", itemStopwatch.ElapsedMilliseconds) with
                {
                    ListDownloadFilesMs = listFilesStopwatch.ElapsedMilliseconds
                });
                continue;
            }

            if (HasUsableStoreTracks(work) && !resetExistingTracks)
            {
                alreadyRegisteredDownloads++;
                DeleteUnreferencedWorkAudioFiles(work);
                cleanupTargets.Add(new StoreArchiveCleanupTarget(
                    metadata.SourceKind,
                    metadata.ExternalWorkId,
                    downloadDirectory,
                    work.Id,
                    work.Tracks.Count,
                    0,
                    FindExistingStoreArchiveManifestPath(work, downloadDirectory)));
                itemStopwatch.Stop();
                diagnostics.Add(StoreTrackImportDiagnosticItem.Skipped(metadata, work.Id, "tracks_already_registered", itemStopwatch.ElapsedMilliseconds) with
                {
                    CompletedFileCount = completedFiles.Count,
                    ZipFileCount = completedFiles.Count(file => Path.GetExtension(file).Equals(".zip", StringComparison.OrdinalIgnoreCase)),
                    DirectAudioFileCount = completedFiles.Count(IsImportableAudioFile),
                    ListDownloadFilesMs = listFilesStopwatch.ElapsedMilliseconds,
                    TrackCount = work.Tracks.Count
                });
                continue;
            }

            if (work.Tracks.Count > 0)
            {
                if (resetExistingTracks)
                {
                    DeleteStoreTrackAudioFiles(work);
                }

                work.Tracks.Clear();
            }

            try
            {
                var trackImports = await BuildStoreTrackImportsAsync(
                    metadata,
                    work,
                    downloadDirectory,
                    completedFiles);
                if (trackImports.Tracks.Count == 0)
                {
                    unsupported++;
                    itemStopwatch.Stop();
                    diagnostics.Add(trackImports.Diagnostics with
                    {
                        Status = "unsupported",
                        Reason = "no_selected_audio",
                        TotalMs = itemStopwatch.ElapsedMilliseconds,
                        ListDownloadFilesMs = listFilesStopwatch.ElapsedMilliseconds
                    });
                    continue;
                }

                var addTracksStopwatch = Stopwatch.StartNew();
                foreach (var track in trackImports.Tracks)
                {
                    work.Tracks.Add(track);
                }
                addTracksStopwatch.Stop();

                worksUpdated++;
                tracksAdded += trackImports.Tracks.Count;
                duplicateAudioSkipped += trackImports.DuplicateAudioSkipped;
                if (trackImports.ArchiveManifestPath is not null)
                {
                    cleanupTargets.Add(new StoreArchiveCleanupTarget(
                        metadata.SourceKind,
                        metadata.ExternalWorkId,
                        downloadDirectory,
                        work.Id,
                        trackImports.Tracks.Count,
                        trackImports.DuplicateAudioSkipped,
                        trackImports.ArchiveManifestPath));
                }

                itemStopwatch.Stop();
                diagnostics.Add(trackImports.Diagnostics with
                {
                    Status = "imported",
                    Reason = "",
                    TotalMs = itemStopwatch.ElapsedMilliseconds,
                    ListDownloadFilesMs = listFilesStopwatch.ElapsedMilliseconds,
                    AddTracksMs = addTracksStopwatch.ElapsedMilliseconds
                });
            }
            catch (Exception ex)
            {
                unsupported++;
                itemStopwatch.Stop();
                diagnostics.Add(StoreTrackImportDiagnosticItem.Skipped(metadata, work.Id, "exception", itemStopwatch.ElapsedMilliseconds) with
                {
                    ListDownloadFilesMs = listFilesStopwatch.ElapsedMilliseconds,
                    Error = ex.Message
                });
            }

            await Task.Yield();
        }

        return new DlsiteDownloadAttachResult(worksUpdated, tracksAdded, noDownload, unsupported, duplicateAudioSkipped, alreadyRegisteredDownloads, cleanupTargets, diagnostics);
    }

    private Task<StoreTrackImportBuildResult> BuildStoreTrackImportsAsync(
        StoreWorkMetadata metadata,
        LibraryWork work,
        string downloadDirectory,
        IReadOnlyList<string> completedFiles)
    {
        return Task.Run<StoreTrackImportBuildResult>(async () =>
        {
            var buildStopwatch = Stopwatch.StartNew();
            var readArchivesMs = 0L;
            var classifyMs = 0L;
            var manifestMs = 0L;
            var copyMs = 0L;
            var directAudioFileCount = 0;
            var zipFileCount = 0;
            var importSources = new List<StoreTrackImportSource>();
            var archiveEntries = new List<StoreArchiveEntryInfo>();
            foreach (var file in completedFiles)
            {
                if (IsImportableAudioFile(file))
                {
                    directAudioFileCount++;
                    importSources.Add(StoreTrackImportSource.FromFile(file));
                    continue;
                }

                if (Path.GetExtension(file).Equals(".zip", StringComparison.OrdinalIgnoreCase))
                {
                    zipFileCount++;
                    var readArchiveStopwatch = Stopwatch.StartNew();
                    var entries = StoreAudioImportClassifier.ReadArchiveEntriesFromZip(file);
                    readArchiveStopwatch.Stop();
                    readArchivesMs += readArchiveStopwatch.ElapsedMilliseconds;
                    archiveEntries.AddRange(entries);
                    importSources.AddRange(entries
                        .Where(entry => IsImportableAudioFile(entry.FullName))
                        .Select(entry => StoreTrackImportSource.FromZipEntry(
                            entry.ZipPath,
                            entry.FullName,
                            entry.Name,
                            entry.ByteLength,
                            entry.CompressedByteLength,
                            entry.LastModified,
                            entry.ZipEntryNameEncoding)));
                }
            }

            importSources = importSources
                .OrderBy(source => source.SortKey, StringComparer.CurrentCultureIgnoreCase)
                .ToList();
            var classifyStopwatch = Stopwatch.StartNew();
            var classifiedSources = StoreAudioImportClassifier.ClassifyAudioSources(importSources);
            classifyStopwatch.Stop();
            classifyMs = classifyStopwatch.ElapsedMilliseconds;
            var selectedSources = classifiedSources
                .Where(source => source.Selected)
                .Select(source => source.Source)
                .ToList();
            if (selectedSources.Count == 0)
            {
                buildStopwatch.Stop();
                return new StoreTrackImportBuildResult(
                    [],
                    null,
                    0,
                    new StoreTrackImportDiagnosticItem(
                        metadata.SourceKind,
                        metadata.ExternalWorkId,
                        work.Id,
                        "unsupported",
                        "no_selected_audio",
                        completedFiles.Count,
                        zipFileCount,
                        directAudioFileCount,
                        archiveEntries.Count,
                        importSources.Count,
                        0,
                        classifiedSources.Count(source => !source.Selected),
                        0,
                        buildStopwatch.ElapsedMilliseconds,
                        0,
                        readArchivesMs,
                        classifyMs,
                        0,
                        0,
                        0,
                        null,
                        []));
            }

            var workDirectory = _libraryStore.CreateWorkDirectory(work.Id);
            var manifestStopwatch = Stopwatch.StartNew();
            var archiveManifestPath = await SaveStoreArchiveImportManifestAsync(
                metadata,
                workDirectory,
                archiveEntries,
                classifiedSources);
            manifestStopwatch.Stop();
            manifestMs = manifestStopwatch.ElapsedMilliseconds;
            var tracks = new List<LibraryTrack>();
            var copyTimings = new List<StoreTrackCopyTiming>();
            var openZipArchives = new Dictionary<string, ZipArchive>(StringComparer.OrdinalIgnoreCase);
            try
            {
                for (var index = 0; index < selectedSources.Count; index++)
                {
                    var trackIndex = index + 1;
                    var source = selectedSources[index];
                    var copyStopwatch = Stopwatch.StartNew();
                    var destination = await CopyStoreTrackSourceAsync(source, workDirectory, trackIndex, openZipArchives);
                    var durationSeconds = await AudioDurationReader.ReadDurationSecondsAsync(destination);
                    copyStopwatch.Stop();
                    copyMs += copyStopwatch.ElapsedMilliseconds;
                    copyTimings.Add(new StoreTrackCopyTiming(
                        trackIndex,
                        source.ZipPath is null ? "file" : "zip",
                        source.DisplayName,
                        source.ByteLength,
                        copyStopwatch.ElapsedMilliseconds));
                    tracks.Add(new LibraryTrack
                    {
                        Id = DlsiteAudioExportParser.CreateLibraryTrackId(metadata.SourceKind, metadata.ExternalWorkId, trackIndex),
                        DiscNumber = 1,
                        TrackNumber = trackIndex,
                        Title = Path.GetFileNameWithoutExtension(source.DisplayName),
                        CreatorName = work.CreatorName,
                        DurationSeconds = durationSeconds,
                        AssetPath = destination
                    });
                }
            }
            finally
            {
                foreach (var archive in openZipArchives.Values)
                {
                    archive.Dispose();
                }
            }

            buildStopwatch.Stop();
            var duplicateAudioSkipped = classifiedSources.Count(source => !source.Selected);
            return new StoreTrackImportBuildResult(
                tracks,
                archiveManifestPath,
                duplicateAudioSkipped,
                new StoreTrackImportDiagnosticItem(
                    metadata.SourceKind,
                    metadata.ExternalWorkId,
                    work.Id,
                    "built",
                    "",
                    completedFiles.Count,
                    zipFileCount,
                    directAudioFileCount,
                    archiveEntries.Count,
                    importSources.Count,
                    selectedSources.Count,
                    duplicateAudioSkipped,
                    tracks.Count,
                    buildStopwatch.ElapsedMilliseconds,
                    0,
                    readArchivesMs,
                    classifyMs,
                    manifestMs,
                    copyMs,
                    0,
                    null,
                    copyTimings
                        .OrderByDescending(timing => timing.ElapsedMs)
                        .Take(10)
                        .ToList()));
        });
    }

    private static async Task<string?> SaveStoreArchiveImportManifestAsync(
        StoreWorkMetadata metadata,
        string workDirectory,
        IReadOnlyList<StoreArchiveEntryInfo> archiveEntries,
        IReadOnlyList<StoreClassifiedAudioSource> classifiedSources)
    {
        if (archiveEntries.Count == 0)
        {
            return null;
        }

        var classifiedByEntry = classifiedSources
            .Where(source => source.Source.ZipPath is not null)
            .ToDictionary(
                source => CreateStoreArchiveEntryKey(source.Source.ZipPath!, source.Source.ZipEntryName),
                source => source,
                StringComparer.OrdinalIgnoreCase);
        var manifests = archiveEntries
            .GroupBy(entry => Path.GetFullPath(entry.ZipPath), StringComparer.OrdinalIgnoreCase)
            .OrderBy(group => group.Key, StringComparer.CurrentCultureIgnoreCase)
            .Select(group =>
            {
                var archiveInfo = new FileInfo(group.Key);
                return new StoreArchiveImportManifest(
                    metadata.SourceKind,
                    metadata.ExternalWorkId,
                    Path.GetFileName(group.Key),
                    archiveInfo.Exists ? archiveInfo.Length : 0,
                    DateTimeOffset.Now,
                    group.Select(entry =>
                    {
                        var key = CreateStoreArchiveEntryKey(entry.ZipPath, entry.FullName);
                        return classifiedByEntry.TryGetValue(key, out var classified)
                            ? new StoreArchiveImportEntry(
                                entry.FullName,
                                entry.Extension,
                                entry.ByteLength,
                                entry.CompressedByteLength,
                                entry.LastModified,
                                classified.ContentKey,
                                classified.Selected,
                                classified.Reason)
                            : new StoreArchiveImportEntry(
                                entry.FullName,
                                entry.Extension,
                                entry.ByteLength,
                                entry.CompressedByteLength,
                                entry.LastModified,
                                "",
                                false,
                                "non_audio");
                    }).ToList());
            })
            .ToList();

        var manifestDirectory = Path.Combine(workDirectory, "store-import");
        Directory.CreateDirectory(manifestDirectory);
        var manifestPath = Path.Combine(manifestDirectory, "archive-manifest.json");
        await File.WriteAllTextAsync(manifestPath, JsonSerializer.Serialize(manifests, StoreImportJsonOptions), StoreImportTextEncoding);
        return manifestPath;
    }

    private static string CreateStoreArchiveEntryKey(string zipPath, string entryName)
    {
        return $"{Path.GetFullPath(zipPath)}\n{entryName}";
    }

    private string FindExistingStoreArchiveManifestPath(LibraryWork work, string downloadDirectory)
    {
        var markerPath = Path.Combine(downloadDirectory, "archive-consumed.json");
        if (File.Exists(markerPath))
        {
            try
            {
                using var document = JsonDocument.Parse(File.ReadAllText(markerPath));
                if (document.RootElement.TryGetProperty("archiveManifestPath", out var manifestElement) &&
                    manifestElement.ValueKind == JsonValueKind.String &&
                    !string.IsNullOrWhiteSpace(manifestElement.GetString()))
                {
                    return manifestElement.GetString()!;
                }
            }
            catch (Exception ex)
            {
                AppLog.Warn("Failed to read store archive marker", ex, new Dictionary<string, object?>
                {
                    ["markerPath"] = markerPath,
                    ["workId"] = work.Id
                });
                // Fall back to the conventional manifest path below.
            }
        }

        return Path.Combine(_libraryStore.GetWorkDirectory(work.Id), "store-import", "archive-manifest.json");
    }

    private static bool HasUsableStoreTracks(LibraryWork work)
    {
        return work.Tracks.Count > 0 &&
            work.Tracks.All(track => !string.IsNullOrWhiteSpace(track.AssetPath) && File.Exists(track.AssetPath));
    }

    private static void DeleteUnreferencedWorkAudioFiles(LibraryWork work)
    {
        var referenced = work.Tracks
            .Select(track => track.AssetPath)
            .Where(path => !string.IsNullOrWhiteSpace(path))
            .Select(path => Path.GetFullPath(path!))
            .ToHashSet(StringComparer.OrdinalIgnoreCase);
        var audioDirectories = referenced
            .Select(Path.GetDirectoryName)
            .Where(directory => !string.IsNullOrWhiteSpace(directory))
            .Select(directory => directory!)
            .Where(directory => string.Equals(Path.GetFileName(directory), "audio", StringComparison.OrdinalIgnoreCase))
            .Distinct(StringComparer.OrdinalIgnoreCase)
            .ToList();

        foreach (var directory in audioDirectories)
        {
            try
            {
                foreach (var file in Directory.EnumerateFiles(directory, "*", SearchOption.TopDirectoryOnly))
                {
                    var fullPath = Path.GetFullPath(file);
                    if (referenced.Contains(fullPath))
                    {
                        continue;
                    }

                    File.Delete(fullPath);
                }
            }
            catch (Exception ex)
            {
                AppLog.Warn("Failed to delete unreferenced Work audio files", ex, new Dictionary<string, object?>
                {
                    ["workId"] = work.Id,
                    ["directory"] = directory
                });
                // Best-effort cleanup. A stale file should not fail import.
            }
        }
    }

    private static void DeleteStoreTrackAudioFiles(LibraryWork work)
    {
        foreach (var track in work.Tracks)
        {
            if (string.IsNullOrWhiteSpace(track.AssetPath))
            {
                continue;
            }

            try
            {
                var fullPath = Path.GetFullPath(track.AssetPath);
                var directory = Path.GetDirectoryName(fullPath);
                if (string.IsNullOrWhiteSpace(directory) ||
                    !string.Equals(Path.GetFileName(directory), "audio", StringComparison.OrdinalIgnoreCase) ||
                    !File.Exists(fullPath))
                {
                    continue;
                }

                File.Delete(fullPath);
            }
            catch (Exception ex)
            {
                AppLog.Warn("Failed to delete existing store Track audio file", ex, TrackContext(track, work));
                // Best-effort reset. A locked stale file should not fail re-import.
            }
        }
    }

    private static StoreArchiveCleanupResult CleanupImportedStoreArchives(
        StoreProviderOption provider,
        IReadOnlyList<StoreArchiveCleanupTarget> targets)
    {
        if (targets.Count == 0)
        {
            return StoreArchiveCleanupResult.Empty;
        }

        var downloadsRoot = FindStoreDownloadsRoot(provider);
        if (downloadsRoot is null || !Directory.Exists(downloadsRoot))
        {
            return new StoreArchiveCleanupResult(0, 0, targets.Count);
        }

        var root = Path.GetFullPath(downloadsRoot);
        var removedArchiveCount = 0;
        var removedArchiveBytes = 0L;
        var failedRemovalCount = 0;
        foreach (var target in targets
            .GroupBy(target => target.DownloadDirectory, StringComparer.OrdinalIgnoreCase)
            .Select(group => group.First()))
        {
            try
            {
                var directory = Path.GetFullPath(target.DownloadDirectory);
                if (!IsPathInsideDirectory(directory, root) || !Directory.Exists(directory))
                {
                    failedRemovalCount++;
                    continue;
                }

                var zipFiles = Directory.EnumerateFiles(directory, "*.zip", SearchOption.TopDirectoryOnly)
                    .OrderBy(file => file, StringComparer.CurrentCultureIgnoreCase)
                    .ToList();
                var targetRemovedArchiveCount = 0;
                var targetRemovedArchiveBytes = 0L;
                foreach (var zipFile in zipFiles)
                {
                    try
                    {
                        var fileInfo = new FileInfo(zipFile);
                        var byteLength = fileInfo.Exists ? fileInfo.Length : 0;
                        File.Delete(zipFile);
                        removedArchiveCount++;
                        removedArchiveBytes += byteLength;
                        targetRemovedArchiveCount++;
                        targetRemovedArchiveBytes += byteLength;
                    }
                    catch (Exception ex)
                    {
                        AppLog.Warn("Failed to delete imported store ZIP", ex, new Dictionary<string, object?>
                        {
                            ["provider"] = provider.Id,
                            ["sourceKind"] = target.SourceKind,
                            ["externalWorkId"] = target.ExternalWorkId,
                            ["workId"] = target.WorkId,
                            ["zipFile"] = zipFile
                        });
                        failedRemovalCount++;
                    }
                }

                var marker = new StoreArchiveConsumedMarker(
                    "imported_and_removed",
                    target.SourceKind,
                    target.ExternalWorkId,
                    target.WorkId,
                    target.TrackCount,
                    target.DuplicateAudioSkipped,
                    target.ArchiveManifestPath,
                    targetRemovedArchiveCount,
                    targetRemovedArchiveBytes,
                    DateTimeOffset.Now);
                File.WriteAllText(
                    Path.Combine(directory, "archive-consumed.json"),
                    JsonSerializer.Serialize(marker, StoreImportJsonOptions),
                    StoreImportTextEncoding);
            }
            catch (Exception ex)
            {
                AppLog.Warn("Failed to clean imported store archive directory", ex, new Dictionary<string, object?>
                {
                    ["provider"] = provider.Id,
                    ["sourceKind"] = target.SourceKind,
                    ["externalWorkId"] = target.ExternalWorkId,
                    ["workId"] = target.WorkId,
                    ["downloadDirectory"] = target.DownloadDirectory
                });
                failedRemovalCount++;
            }
        }

        return new StoreArchiveCleanupResult(removedArchiveCount, removedArchiveBytes, failedRemovalCount);
    }

    private static void CopyStoreTrackImportDiagnosticsToClipboard(
        StoreProviderOption provider,
        int totalCandidates,
        DlsiteDownloadAttachResult attachResult,
        StoreArchiveCleanupResult cleanupResult)
    {
        try
        {
            var slowestItems = attachResult.Diagnostics
                .Where(item => item.TotalMs > 0)
                .OrderByDescending(item => item.TotalMs)
                .Take(30)
                .ToList();
            var slowestCopies = attachResult.Diagnostics
                .SelectMany(item => item.SlowCopies.Select(copy => copy with
                {
                    SourceKind = item.SourceKind,
                    ExternalWorkId = item.ExternalWorkId
                }))
                .OrderByDescending(copy => copy.ElapsedMs)
                .Take(30)
                .ToList();
            var report = new StoreTrackImportDiagnosticReport(
                DateTimeOffset.Now,
                provider.Id,
                provider.Label,
                totalCandidates,
                attachResult.WorksUpdated,
                attachResult.TracksAdded,
                attachResult.MissingDownloads,
                attachResult.UnsupportedDownloads,
                attachResult.DuplicateAudioSkipped,
                cleanupResult.RemovedArchiveCount,
                cleanupResult.RemovedArchiveBytes,
                cleanupResult.FailedRemovalCount,
                new StoreTrackImportDiagnosticTotals(
                    attachResult.Diagnostics.Count,
                    attachResult.Diagnostics.Count(item => item.Status == "imported"),
                    attachResult.Diagnostics.Count(item => item.Status == "skipped"),
                    attachResult.Diagnostics.Count(item => item.Status == "unsupported"),
                    attachResult.Diagnostics.Count(item => item.Reason == "exception"),
                    attachResult.Diagnostics.Sum(item => item.TotalMs),
                    attachResult.Diagnostics.Sum(item => item.ListDownloadFilesMs),
                    attachResult.Diagnostics.Sum(item => item.ReadArchivesMs),
                    attachResult.Diagnostics.Sum(item => item.ClassifyMs),
                    attachResult.Diagnostics.Sum(item => item.ManifestMs),
                    attachResult.Diagnostics.Sum(item => item.CopyMs),
                    attachResult.Diagnostics.Sum(item => item.AddTracksMs)),
                slowestItems,
                slowestCopies,
                attachResult.Diagnostics);

            var package = new DataPackage();
            package.SetText(JsonSerializer.Serialize(report, StoreImportJsonOptions));
            Clipboard.SetContent(package);
            Clipboard.Flush();
        }
        catch (Exception ex)
        {
            AppLog.Warn("Failed to copy store Track import diagnostics to clipboard", ex, new Dictionary<string, object?>
            {
                ["provider"] = provider.Id,
                ["totalCandidates"] = totalCandidates
            });
            // Diagnostics must never make the import itself fail.
        }
    }

    private const int StoreTrackCopyBufferSize = 1024 * 1024;

    private static async Task<string> CopyStoreTrackSourceAsync(
        StoreTrackImportSource source,
        string workDirectory,
        int index,
        IDictionary<string, ZipArchive> openZipArchives)
    {
        var kindDirectory = Path.Combine(workDirectory, "audio");
        Directory.CreateDirectory(kindDirectory);
        var destination = Path.Combine(kindDirectory, $"{index:000}-{SanitizeLocalFileName(source.DisplayName)}");
        if (source.ZipPath is null)
        {
            await using var fileInput = new FileStream(
                source.FilePath,
                FileMode.Open,
                FileAccess.Read,
                FileShare.Read,
                StoreTrackCopyBufferSize,
                FileOptions.Asynchronous | FileOptions.SequentialScan);
            await using var fileOutput = new FileStream(
                destination,
                FileMode.Create,
                FileAccess.Write,
                FileShare.None,
                StoreTrackCopyBufferSize,
                FileOptions.Asynchronous | FileOptions.SequentialScan);
            await fileInput.CopyToAsync(fileOutput, StoreTrackCopyBufferSize);
            return destination;
        }

        if (!openZipArchives.TryGetValue(source.ZipPath, out var archive))
        {
            archive = StoreAudioImportClassifier.OpenZipArchive(source.ZipPath, source.ZipEntryNameEncoding);
            openZipArchives[source.ZipPath] = archive;
        }

        var entry = archive.GetEntry(source.ZipEntryName);
        if (entry is null)
        {
            throw new FileNotFoundException("ZIP内の音声ファイルを開けませんでした。", source.ZipEntryName);
        }

        await using var zipInput = entry.Open();
        await using var zipOutput = new FileStream(
            destination,
            FileMode.Create,
            FileAccess.Write,
            FileShare.None,
            StoreTrackCopyBufferSize,
            FileOptions.Asynchronous | FileOptions.SequentialScan);
        await zipInput.CopyToAsync(zipOutput, StoreTrackCopyBufferSize);
        return destination;
    }

    private async Task<LibraryWork> CreateWorkFromLocalImportPlanAsync(LocalFileImportPlan importPlan)
    {
        var workId = Guid.NewGuid().ToString("n");
        var workDirectory = _libraryStore.CreateWorkDirectory(workId);
        var work = new LibraryWork
        {
            Id = workId,
            WorkTitle = importPlan.SourceName,
            WorkKind = "other",
            CreatorName = "不明なクリエイター",
            Creators = [new LibraryCreator { Name = "不明なクリエイター" }],
            SourceKind = "local_files",
            ImportedAt = DateTimeOffset.Now,
            Tracks = []
        };

        var trackIndex = 1;
        foreach (var audioFile in importPlan.AudioFiles)
        {
            var destination = CopyImportAsset(audioFile.Path, workDirectory, "audio", trackIndex);
            var durationSeconds = await AudioDurationReader.ReadDurationSecondsAsync(destination);
            work.Tracks.Add(new LibraryTrack
            {
                DiscNumber = audioFile.DiscNumber,
                TrackNumber = audioFile.TrackNumber,
                Title = audioFile.Title,
                CreatorName = work.CreatorName,
                DurationSeconds = durationSeconds,
                AssetPath = destination
            });
            trackIndex++;
        }

        var extraIndex = 1;
        foreach (var assetFile in importPlan.CompanionFiles)
        {
            var kind = GetCompanionAssetKind(assetFile);
            var destination = CopyImportAsset(assetFile, workDirectory, kind, extraIndex);
            var asset = LocalAssetFactory.Create(work, destination, kind, extraIndex);
            work.Assets.Add(asset);
            if (kind == "cover_image" && string.IsNullOrWhiteSpace(work.CoverAssetPath))
            {
                work.CoverAssetPath = destination;
            }

            extraIndex++;
        }

        return work;
    }

    private static async Task<int> BackfillLocalImportDurationsAsync(IEnumerable<LibraryWork> works)
    {
        var updatedCount = 0;
        foreach (var work in works.Where(work => work.SourceKind == "local_files"))
        {
            foreach (var track in work.Tracks.Where(ShouldBackfillDuration))
            {
                var durationSeconds = await AudioDurationReader.ReadDurationSecondsAsync(track.AssetPath);
                if (durationSeconds <= 0)
                {
                    continue;
                }

                track.DurationSeconds = durationSeconds;
                track.PlaybackPositionSeconds = Math.Min(track.PlaybackPositionSeconds, durationSeconds);
                updatedCount++;
            }
        }

        return updatedCount;
    }

    private static bool ShouldBackfillDuration(LibraryTrack track)
    {
        return track.DurationSeconds <= 0 &&
            !string.IsNullOrWhiteSpace(track.AssetPath) &&
            File.Exists(track.AssetPath);
    }

    private async Task<bool> ShowLocalFileImportPreviewAsync(LocalFileImportPlan importPlan)
    {
        var discCount = importPlan.AudioFiles
            .Select(track => track.DiscNumber)
            .Distinct()
            .Count();
        var previews = importPlan.AudioFiles
            .Select(track => new LocalImportTrackPreview(
                track.TrackNumber,
                track.ImportTitle,
                track.Title))
            .ToList();

        var availableWidth = ActualWidth > 0 ? ActualWidth : 1100;
        var availableHeight = ActualHeight > 0 ? ActualHeight : 720;
        var dialogWidth = Math.Min(Math.Max(availableWidth - 120, 680), 980);
        var dialogHeight = Math.Min(Math.Max(availableHeight - 120, 520), 760);
        var contentWidth = Math.Max(600, dialogWidth - 48);
        var contentHeight = Math.Max(380, dialogHeight - 132);

        var content = new Grid
        {
            Width = contentWidth,
            Height = contentHeight,
            RowSpacing = 12
        };
        content.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        content.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });

        var summary = new StackPanel { Spacing = 4 };
        summary.Children.Add(new TextBlock
        {
            Text = importPlan.SourceName,
            FontSize = 18,
            FontWeight = Microsoft.UI.Text.FontWeights.SemiBold,
            TextTrimming = TextTrimming.CharacterEllipsis
        });
        summary.Children.Add(new TextBlock
        {
            Text = $"{previews.Count} トラック / {discCount} ディスク / {importPlan.CompanionFiles.Count} 画像",
            Foreground = (Brush)Application.Current.Resources["TextFillColorSecondaryBrush"]
        });
        summary.Children.Add(new TextBlock
        {
            Text = importPlan.SourcePath,
            FontSize = 12,
            Foreground = (Brush)Application.Current.Resources["TextFillColorTertiaryBrush"],
            TextTrimming = TextTrimming.CharacterEllipsis
        });
        content.Children.Add(summary);

        var trackList = new ListView
        {
            Header = "トラック",
            ItemsSource = previews,
            ItemTemplate = CreateLocalImportTrackTemplate(),
            SelectionMode = ListViewSelectionMode.None,
            HorizontalAlignment = HorizontalAlignment.Stretch,
            VerticalAlignment = VerticalAlignment.Stretch
        };
        Grid.SetRow(trackList, 1);
        content.Children.Add(trackList);

        var dialog = new ContentDialog
        {
            XamlRoot = XamlRoot,
            Title = "フォルダ取り込みの確認",
            Content = content,
            PrimaryButtonText = "取り込む",
            CloseButtonText = "キャンセル",
            DefaultButton = ContentDialogButton.Primary,
            MinWidth = dialogWidth,
            MaxWidth = dialogWidth
        };
        dialog.Translation = new Vector3((float)Math.Max(0, (availableWidth - dialogWidth) / 2), 0, 0);
        dialog.Resources["ContentDialogMinWidth"] = dialogWidth;
        dialog.Resources["ContentDialogMaxWidth"] = dialogWidth;
        dialog.Resources["ContentDialogMaxHeight"] = dialogHeight;

        var result = await dialog.ShowAsync();
        return result == ContentDialogResult.Primary;
    }

    private static string CopyImportAsset(string sourcePath, string workDirectory, string kind, int index)
    {
        var kindDirectory = Path.Combine(workDirectory, kind);
        Directory.CreateDirectory(kindDirectory);
        var destination = Path.Combine(kindDirectory, $"{index:000}-{SanitizeLocalFileName(Path.GetFileName(sourcePath))}");
        File.Copy(sourcePath, destination, overwrite: true);
        return destination;
    }

    private static bool IsImportableAudioFile(string path)
    {
        return Path.GetExtension(path).ToLowerInvariant() is ".wav" or ".flac" or ".opus" or ".ogg" or ".mp3" or ".m4a" or ".aac" or ".wma";
    }

    private static bool IsImportableCompanionAsset(string path)
    {
        return Path.GetExtension(path).ToLowerInvariant() is ".jpg" or ".jpeg" or ".png" or ".webp";
    }

    private static string GetCompanionAssetKind(string path)
    {
        var fileName = Path.GetFileName(path).ToLowerInvariant();
        return Path.GetExtension(path).ToLowerInvariant() switch
        {
            ".jpg" or ".jpeg" or ".png" or ".webp" => "cover_image",
            _ => "cover_image"
        };
    }

    private static string GetImageExtension(string? mediaType, Uri uri)
    {
        return mediaType?.ToLowerInvariant() switch
        {
            "image/jpeg" or "image/jpg" => ".jpg",
            "image/png" => ".png",
            "image/webp" => ".webp",
            _ => Path.GetExtension(uri.AbsolutePath).ToLowerInvariant() switch
            {
                ".jpg" or ".jpeg" => ".jpg",
                ".png" => ".png",
                ".webp" => ".webp",
                _ => ".jpg"
            }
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

    private static string? FindRepositoryLocalPath(params string[] parts)
    {
        var root = FindRepositoryRoot();
        return root is null ? null : Path.Combine([root, .. parts]);
    }

    private static string? FindStoreExportPath(StoreProviderOption provider)
    {
        return Path.Combine(GetStoreBrowserRoot(), provider.Id, "exports", "audio-works.json");
    }

    private static string FindRegisteredStoreWorkIdsPath(StoreProviderOption provider)
    {
        return Path.Combine(GetStoreBrowserRoot(), provider.Id, "exports", "registered-work-ids.json");
    }

    private static string? FindStoreDownloadsRoot(StoreProviderOption provider)
    {
        return Path.Combine(GetStoreBrowserRoot(), provider.Id, "downloads");
    }

    private async Task WriteRegisteredStoreWorkIdsAsync(StoreProviderOption provider)
    {
        var ids = _works
            .Where(HasUsableStoreTracks)
            .Select(work => FindStoreExternalWorkId(work, provider))
            .Where(id => !string.IsNullOrWhiteSpace(id))
            .Select(id => id!)
            .Distinct(StringComparer.OrdinalIgnoreCase)
            .OrderBy(id => id, StringComparer.OrdinalIgnoreCase)
            .ToList();
        var path = FindRegisteredStoreWorkIdsPath(provider);
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        await File.WriteAllTextAsync(
            path,
            JsonSerializer.Serialize(new StoreRegisteredWorkIds(provider.Id, DateTimeOffset.Now, ids), StoreImportJsonOptions),
            StoreImportTextEncoding);
    }

    private static string? FindStoreExternalWorkId(LibraryWork work, StoreProviderOption provider)
    {
        foreach (var alias in work.SearchAliases)
        {
            var trimmed = alias.Trim();
            if (IsProviderExternalWorkId(trimmed, provider))
            {
                return trimmed;
            }
        }

        var prefix = $"work_{provider.Id}_";
        return work.Id.StartsWith(prefix, StringComparison.OrdinalIgnoreCase)
            ? work.Id[prefix.Length..]
            : null;
    }

    private static bool IsProviderExternalWorkId(string value, StoreProviderOption provider)
    {
        return provider.Id switch
        {
            "dmm" => value.StartsWith("d_", StringComparison.OrdinalIgnoreCase),
            "dlsite" => Regex.IsMatch(value, "^[RBV]J\\d+", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant),
            _ => false
        };
    }

    private static string GetStoreBrowserRoot()
    {
        var configuredPath =
            Environment.GetEnvironmentVariable("AUDIXA_STORE_BROWSER_ROOT") ??
            Environment.GetEnvironmentVariable("AUDIXA_STORE_BROWSER_ROOT", EnvironmentVariableTarget.User) ??
            Environment.GetEnvironmentVariable("AUDIXA_STORE_BROWSER_ROOT", EnvironmentVariableTarget.Machine);
        if (!string.IsNullOrWhiteSpace(configuredPath))
        {
            return Path.GetFullPath(Environment.ExpandEnvironmentVariables(configuredPath.Trim()));
        }

        return FindRepositoryLocalPath("local", "store-browser") ??
            Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                "Audixa",
                "store-browser");
    }

    private static int CountStoreDownloadManifestResults(StoreProviderOption provider, string reason)
    {
        var downloadsRoot = FindStoreDownloadsRoot(provider);
        if (downloadsRoot is null)
        {
            return 0;
        }

        var manifestPath = Path.Combine(downloadsRoot, "download-manifest.json");
        if (!File.Exists(manifestPath))
        {
            return 0;
        }

        using var document = ReadStoreJsonDocument(manifestPath, "ダウンロード結果");
        if (!document.RootElement.TryGetProperty("results", out var results) ||
            results.ValueKind != JsonValueKind.Array)
        {
            throw new InvalidOperationException($"ダウンロード結果の形式が不正です: {manifestPath}");
        }

        return results.EnumerateArray().Count(result =>
            result.TryGetProperty("status", out var statusElement) &&
            statusElement.ValueKind == JsonValueKind.String &&
            string.Equals(statusElement.GetString(), "skipped", StringComparison.OrdinalIgnoreCase) &&
            result.TryGetProperty("reason", out var reasonElement) &&
            reasonElement.ValueKind == JsonValueKind.String &&
            string.Equals(reasonElement.GetString(), reason, StringComparison.OrdinalIgnoreCase));
    }

    private static StoreDownloadBatch ReadLatestStoreDownloadBatch(StoreProviderOption provider)
    {
        var downloadsRoot = FindStoreDownloadsRoot(provider);
        if (downloadsRoot is null)
        {
            return new StoreDownloadBatch(new HashSet<string>(StringComparer.OrdinalIgnoreCase), 0);
        }

        var manifestPath = Path.Combine(downloadsRoot, "download-manifest.json");
        if (!File.Exists(manifestPath))
        {
            return new StoreDownloadBatch(new HashSet<string>(StringComparer.OrdinalIgnoreCase), 0);
        }

        using var document = ReadStoreJsonDocument(manifestPath, "ダウンロード結果");
        var root = document.RootElement;
        var attempted = GetJsonInt(root, "attempted") ?? 0;
        if (!root.TryGetProperty("results", out var results) ||
            results.ValueKind != JsonValueKind.Array)
        {
            throw new InvalidOperationException($"ダウンロード結果の形式が不正です: {manifestPath}");
        }

        var downloadedIds = results.EnumerateArray()
            .Where(result =>
                result.TryGetProperty("status", out var statusElement) &&
                statusElement.ValueKind == JsonValueKind.String &&
                string.Equals(statusElement.GetString(), "downloaded", StringComparison.OrdinalIgnoreCase))
            .Select(result => GetJsonString(result, "externalWorkId"))
            .Where(id => !string.IsNullOrWhiteSpace(id))
            .Select(id => id!)
            .ToHashSet(StringComparer.OrdinalIgnoreCase);
        return new StoreDownloadBatch(downloadedIds, attempted);
    }

    private static JsonDocument ReadStoreJsonDocument(string path, string label)
    {
        try
        {
            return JsonDocument.Parse(File.ReadAllText(path));
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or JsonException)
        {
            throw new InvalidOperationException($"{label}を読み取れませんでした: {path}\n{ex.Message}", ex);
        }
    }

    private static string? FindRepositoryRoot()
    {
        var directory = new DirectoryInfo(AppContext.BaseDirectory);
        while (directory is not null)
        {
            if (File.Exists(Path.Combine(directory.FullName, "package.json")) &&
                Directory.Exists(Path.Combine(directory.FullName, "apps")))
            {
                return directory.FullName;
            }

            directory = directory.Parent;
        }

        return null;
    }

    private static int? TryReadDlsiteAudioExportCount(string? exportPath)
    {
        if (string.IsNullOrWhiteSpace(exportPath) || !File.Exists(exportPath))
        {
            return null;
        }

        try
        {
            var json = File.ReadAllText(exportPath);
            return DlsiteAudioExportParser.Parse(json).Count;
        }
        catch (Exception ex)
        {
            AppLog.Warn("Store audio export count read failed", ex, new Dictionary<string, object?>
            {
                ["exportPath"] = exportPath
            });
            return null;
        }
    }

    private static int CountDownloadedDlsiteWorks(string? downloadsRoot)
    {
        if (string.IsNullOrWhiteSpace(downloadsRoot) || !Directory.Exists(downloadsRoot))
        {
            return 0;
        }

        return Directory.EnumerateDirectories(downloadsRoot)
            .Count(directory => Directory.EnumerateFiles(directory, "*", SearchOption.TopDirectoryOnly)
                .Any(file => !file.EndsWith(".crdownload", StringComparison.OrdinalIgnoreCase)));
    }

    private static string FormatCount(int? count)
    {
        return count is null ? "未更新" : count.Value.ToString(CultureInfo.CurrentCulture);
    }

    private static int? ParsePositiveInt(string value)
    {
        return int.TryParse(value.Trim(), NumberStyles.None, CultureInfo.InvariantCulture, out var parsed) && parsed > 0
            ? parsed
            : null;
    }

    private static async Task<StoreBrowserCommandResult> RunStoreBrowserCommandAsync(
        string repositoryRoot,
        StoreProviderOption provider,
        string command,
        int? limit,
        bool force,
        Action<StoreBrowserProgressEvent>? progress = null)
    {
        var arguments = new List<string>
        {
            "-ExecutionPolicy",
            "Bypass",
            "-File",
            Path.Combine(repositoryRoot, "tools", "store-browser.ps1"),
            "-Command",
            command,
            "-Provider",
            provider.Id,
            "-Url",
            provider.LibraryUrl,
            "-MinDelayMs",
            "1000"
        };
        if (limit is not null)
        {
            arguments.Add("-Limit");
            arguments.Add(limit.Value.ToString(CultureInfo.InvariantCulture));
        }

        if (force)
        {
            arguments.Add("-Force");
        }

        var output = new StringBuilder();
        var error = new StringBuilder();
        var outputLock = new object();
        var storeBrowserRoot = GetStoreBrowserRoot();
        using var process = new Process
        {
            StartInfo = new ProcessStartInfo
            {
                FileName = "powershell",
                WorkingDirectory = repositoryRoot,
                UseShellExecute = false,
                CreateNoWindow = true,
                RedirectStandardOutput = true,
                RedirectStandardError = true,
                StandardOutputEncoding = Encoding.UTF8,
                StandardErrorEncoding = Encoding.UTF8
            },
            EnableRaisingEvents = true
        };

        foreach (var argument in arguments)
        {
            process.StartInfo.ArgumentList.Add(argument);
        }

        process.StartInfo.Environment["AUDIXA_STORE_BROWSER_ROOT"] = storeBrowserRoot;
        var commandContext = new Dictionary<string, object?>
        {
            ["repositoryRoot"] = repositoryRoot,
            ["scriptPath"] = Path.Combine(repositoryRoot, "tools", "store-browser.ps1"),
            ["command"] = command,
            ["provider"] = provider.Id,
            ["providerUrlHost"] = new Uri(provider.LibraryUrl).Host,
            ["limit"] = limit,
            ["force"] = force,
            ["storeBrowserRoot"] = storeBrowserRoot
        };

        process.OutputDataReceived += (_, args) =>
        {
            if (args.Data is not null)
            {
                if (TryParseStoreBrowserProgress(args.Data, out var progressEvent))
                {
                    progress?.Invoke(progressEvent);
                }

                lock (outputLock)
                {
                    output.AppendLine(args.Data);
                }
            }
        };
        process.ErrorDataReceived += (_, args) =>
        {
            if (args.Data is not null)
            {
                lock (outputLock)
                {
                    error.AppendLine(args.Data);
                }
            }
        };

        AppLog.Info("Store browser command started", commandContext);
        try
        {
            process.Start();
            process.BeginOutputReadLine();
            process.BeginErrorReadLine();
            await process.WaitForExitAsync();
            lock (outputLock)
            {
                var result = new StoreBrowserCommandResult(process.ExitCode, output.ToString(), error.ToString());
                var completedContext = new Dictionary<string, object?>(commandContext)
                {
                    ["exitCode"] = process.ExitCode,
                    ["stdoutLength"] = result.StandardOutput.Length,
                    ["stderrLength"] = result.StandardError.Length
                };
                AppLog.Info("Store browser command completed", completedContext);
                return result;
            }
        }
        catch (Exception ex)
        {
            AppLog.Error("Store browser command failed", ex, commandContext);
            throw;
        }
    }

    private static bool TryParseStoreBrowserProgress(string line, out StoreBrowserProgressEvent progress)
    {
        progress = default!;
        const string prefix = "PROGRESS_JSON ";
        if (!line.StartsWith(prefix, StringComparison.Ordinal))
        {
            return false;
        }

        try
        {
            using var document = JsonDocument.Parse(line[prefix.Length..]);
            var root = document.RootElement;
            progress = new StoreBrowserProgressEvent(
                GetJsonString(root, "phase") ?? "",
                GetJsonInt(root, "current") ?? 0,
                GetJsonInt(root, "total") ?? 0,
                GetJsonString(root, "externalWorkId") ?? "",
                GetJsonString(root, "status") ?? "",
                GetJsonString(root, "reason") ?? "");
            return true;
        }
        catch (Exception ex)
        {
            AppLog.Warn("Store browser progress parse failed", ex, new Dictionary<string, object?>
            {
                ["line"] = line.Length <= 500 ? line : line[..500]
            });
            return false;
        }
    }

    private static string? GetJsonString(JsonElement element, string propertyName)
    {
        return element.TryGetProperty(propertyName, out var value) && value.ValueKind == JsonValueKind.String
            ? value.GetString()
            : null;
    }

    private static int? GetJsonInt(JsonElement element, string propertyName)
    {
        return element.TryGetProperty(propertyName, out var value) && value.ValueKind == JsonValueKind.Number && value.TryGetInt32(out var result)
            ? result
            : null;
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
            SetStatus("待機中");
            await ShowCdNotFoundDialogAsync();
            return;
        }

        var selectedDrive = drives[0];
        var defaultTitle = $"CDワーク {DateTimeOffset.Now:yyyyMMdd HHmm}";
        IReadOnlyList<DiscMetadataCandidate> metadataCandidates = [];
        var metadataOptions = new ObservableCollection<MetadataOption>(CreateMetadataOptions(metadataCandidates));
        var selectedMetadataOption = SelectDefaultMetadataOption(metadataOptions);
        var discMetadata = selectedMetadataOption.Metadata;
        var defaultWorkTitle = defaultTitle;
        var defaultCreatorName = "不明なクリエイター";
        var defaultWorkKind = InferWorkKind(discMetadata);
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
        var creatorBox = new TextBox
        {
            Header = "クリエイター",
            Text = defaultCreatorName,
            PlaceholderText = "クリエイター、サークル、ナレーター、レーベル、出版社"
        };
        var workKindBox = new ComboBox
        {
            Header = "種別",
            ItemsSource = WorkKindOptions,
            SelectedItem = FindWorkKindOption(defaultWorkKind),
            HorizontalAlignment = HorizontalAlignment.Stretch
        };
        var tagsBox = new TextBox
        {
            Header = "タグ",
            Text = FormatEditableTags(defaultTags),
            PlaceholderText = "例: 朗読, CD取り込み"
        };
        var coverOptions = CreateCoverOptions([]);
        var metadataSearchBox = new TextBox
        {
            PlaceholderText = "ワーク名、トラック名、品番で検索"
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
            defaultCreatorName = option.Metadata?.CreatorName ?? "不明なクリエイター";
            defaultWorkKind = InferWorkKind(option.Metadata);
            defaultTags = InferTags(option.Metadata);
            if (updateFields)
            {
                try
                {
                    suppressFieldEditTracking = true;
                    workTitleBox.Text = defaultWorkTitle;
                    creatorBox.Text = defaultCreatorName;
                    workKindBox.SelectedItem = FindWorkKindOption(defaultWorkKind);
                    tagsBox.Text = FormatEditableTags(defaultTags);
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
            NowPlayingWorkText.Text = "ワークまたはトラックを選択";
            SetNowPlayingCoverImageSource(null);
            UpdateNowPlayingSourceLink(null);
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
                importPlaybackStatusText.Text = $"トラック {track.TrackNumber:00} を準備中";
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
                NowPlayingWorkText.Text = "CDプレビュー";
                SetNowPlayingCoverImageSource(null);
                UpdateNowPlayingSourceLink(null);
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
        tagsBox.TextChanged += (_, _) =>
        {
            if (!suppressFieldEditTracking)
            {
                userEditedFields = true;
            }
        };

        trackPreviewList.SelectionChanged += async (_, _) =>
        {
            try
            {
                if (trackPreviewList.SelectedItem is ImportTrackPreview track)
                {
                    await PlayImportTrackPreviewAsync(track);
                }
            }
            catch (Exception ex)
            {
                AppLog.Error("Import Track preview selection failed", ex);
            }
        };

        metadataList.SelectionChanged += async (_, _) =>
        {
            try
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
            }
            catch (Exception ex)
            {
                AppLog.Error("Import metadata selection failed", ex);
            }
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
            try
            {
                if (driveBox.SelectedItem is not CompactDiscDrive drive ||
                    ReferenceEquals(drive, selectedDrive))
                {
                    return;
                }

                selectedDrive = drive;
                defaultTitle = $"CDワーク {DateTimeOffset.Now:yyyyMMdd HHmm}";
                userEditedFields = false;
                metadataList.IsEnabled = false;
                metadataSearchButton.IsEnabled = false;
                metadataSearchStatusText.Text = "選択したドライブのメタデータ候補を取得中";
                metadataCandidates = await LookupDiscMetadataCandidatesAsync(selectedDrive);
            }
            catch (Exception ex)
            {
                AppLog.Error("CD drive selection failed", ex);
                metadataSearchStatusText.Text = $"ドライブ選択の処理に失敗しました: {ex.Message}";
                metadataList.IsEnabled = true;
                metadataSearchButton.IsEnabled = true;
                return;
            }
            try
            {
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
            }
            catch (Exception ex)
            {
                AppLog.Error("CD drive metadata refresh failed", ex);
                metadataSearchStatusText.Text = $"候補の更新に失敗しました: {ex.Message}";
                metadataSearchButton.IsEnabled = true;
                metadataList.IsEnabled = true;
            }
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
                AppLog.Error("Import metadata search failed", ex);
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
            try
            {
                if (args.Key != Windows.System.VirtualKey.Enter)
                {
                    return;
                }

                args.Handled = true;
                await SearchMetadataAsync();
            }
            catch (Exception ex)
            {
                AppLog.Error("Import metadata search key handler failed", ex);
            }
        };

        metadataSearchButton.Click += async (_, _) =>
        {
            try
            {
                await SearchMetadataAsync();
            }
            catch (Exception ex)
            {
                AppLog.Error("Import metadata search button handler failed", ex);
            }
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
        fieldsPanel.Children.Add(creatorBox);
        fieldsPanel.Children.Add(workKindBox);
        fieldsPanel.Children.Add(tagsBox);
        detailPanel.Children.Add(fieldsPanel);
        Grid.SetRow(trackPreviewList, 1);
        detailPanel.Children.Add(trackPreviewList);

        var dialog = new ContentDialog
        {
            XamlRoot = XamlRoot,
            Title = "CDを取り込む",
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
                AppLog.Error("Initial CD metadata load failed", ex);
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

        var workId = Guid.NewGuid().ToString("n");
        var workDirectory = _libraryStore.CreateWorkDirectory(workId);
        discMetadata = await ResolveSelectedMetadataDetailAsync(selectedDrive, discMetadata);
        using var ripControl = new CdRipControl();
        using var ripCancellation = new CancellationTokenSource();
        _activeImportControl = ripControl;
        _activeImportCancellation = ripCancellation;
        var request = new CdRipRequest(
            selectedDrive,
            NormalizeRequired(workTitleBox.Text, defaultWorkTitle),
            NormalizeRequired(creatorBox.Text, defaultCreatorName),
            (workKindBox.SelectedItem as WorkKindOption)?.Value ?? defaultWorkKind,
            ParseEditableTags(tagsBox.Text),
            workDirectory,
            discMetadata,
            ripControl);

        try
        {
            ShowImportJob(request.WorkTitle, "準備中", "CD取り込みを開始しています", 0);
            SetStatus("CD取り込みを開始中");

            var progress = new Progress<CdRipProgress>(ripProgress =>
            {
                UpdateImportJobProgress(ripProgress);
                SetStatus(ripProgress.Message);
            });

            var work = await Task.Run(() => _cdRippingService.RipAsync(request, progress, ripCancellation.Token).GetAwaiter().GetResult(), ripCancellation.Token);
            await SaveCoverArtAsync(work, selectedCoverArt, workDirectory);
            _works.Insert(0, work);
            await _libraryStore.SaveAsync(_works);
            ApplyLibraryFilters(selectFirstIfNeeded: false);
            UpdateLibrarySummary();
            SelectWork(work);
            SetStatus("CD取り込みが完了しました");
        }
        catch (OperationCanceledException)
        {
            AppLog.Warn("CD import canceled", new Dictionary<string, object?>
            {
                ["workId"] = workId,
                ["workTitle"] = request.WorkTitle,
                ["driveLetter"] = selectedDrive.DriveLetter
            });
            SetStatus("CD取り込みをキャンセルしました");
            await ShowMessageAsync("CD取り込みをキャンセルしました", "途中まで作成されたファイルはワーク保存フォルダに残る場合があります。");
        }
        catch (Exception ex)
        {
            AppLog.Error("CD import failed", ex, new Dictionary<string, object?>
            {
                ["workId"] = workId,
                ["workTitle"] = request.WorkTitle,
                ["driveLetter"] = selectedDrive.DriveLetter,
                ["workDirectory"] = workDirectory
            });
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

    private async Task SaveCoverArtAsync(LibraryWork work, CoverArtImage? coverArt, string workDirectory)
    {
        if (coverArt is null)
        {
            return;
        }

        try
        {
            SetStatus("カバー画像を取得中");
            UpdateImportJobStep("カバー画像を取得中", "ワーク画像を保存しています", 1);
            ClearCachedCoverImage(work.CoverAssetPath);
            work.CoverAssetPath = await _coverArtService.DownloadPreferredAsync(coverArt, workDirectory);
            ClearCachedCoverImage(work.CoverAssetPath);
        }
        catch (Exception ex)
        {
            AppLog.Warn("CD cover download skipped after failure", ex, WorkContext(work, new Dictionary<string, object?>
            {
                ["coverUri"] = coverArt.PreferredDisplayUri
            }));
            // Cover art is enrichment data; a missing or unavailable image should not fail the CD import.
        }
    }

    private void ShowImportJob(string WorkTitle, string trackText, string detailText, double percent)
    {
        ImportJobPanel.Visibility = Visibility.Visible;
        PauseImportJobButton.IsEnabled = true;
        ResumeImportJobButton.IsEnabled = false;
        CancelImportJobButton.IsEnabled = true;
        ImportJobTitleText.Text = "CDを取り込み中";
        ImportJobWorkText.Text = WorkTitle;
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
            ? $"トラック {progress.TrackNumber:00} / {progress.TrackCount}"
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
        catch (Exception ex)
        {
            AppLog.Warn("Cover art candidate lookup failed", ex, new Dictionary<string, object?>
            {
                ["source"] = metadata.Source,
                ["sourceId"] = metadata.SourceId,
                ["releaseTitle"] = metadata.ReleaseTitle
            });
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
        catch (Exception ex)
        {
            AppLog.Warn("Disc metadata candidate lookup failed", ex, new Dictionary<string, object?>
            {
                ["discId"] = drive.TableOfContents.DiscId,
                ["driveLetter"] = drive.DriveLetter
            });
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
        catch (Exception ex)
        {
            AppLog.Warn("External metadata search failed", ex, new Dictionary<string, object?>
            {
                ["keyword"] = keyword,
                ["discId"] = drive.TableOfContents.DiscId,
                ["driveLetter"] = drive.DriveLetter
            });
            return [];
        }
        finally
        {
            SetStatus("待機中");
        }
    }

    private async Task<IReadOnlyList<DiscMetadataCandidate>> SearchExternalMetadataCandidatesForWorkAsync(
        LibraryWork work,
        string keyword,
        IProgress<string>? progress = null)
    {
        try
        {
            SetStatus("外部メタデータ候補を検索中");
            return await _externalMetadataSearchService.SearchAsync(keyword, CreateSyntheticTableOfContents(work), progress);
        }
        finally
        {
            SetStatus("待機中");
        }
    }

    private static CdTableOfContents CreateSyntheticTableOfContents(LibraryWork work)
    {
        var tracks = work.Tracks
            .OrderBy(track => track.DiscNumber)
            .ThenBy(track => track.TrackNumber)
            .ToList();
        if (tracks.Count == 0)
        {
            return new CdTableOfContents(1, 1, 150, [150]);
        }

        var offsets = new List<int>();
        var currentOffset = 150;
        foreach (var track in tracks)
        {
            offsets.Add(currentOffset);
            currentOffset += Math.Max(1, track.DurationSeconds) * 75;
        }

        return new CdTableOfContents(1, tracks.Count, currentOffset, offsets);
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
        catch (Exception ex)
        {
            AppLog.Warn("Selected metadata detail lookup failed", ex, new Dictionary<string, object?>
            {
                ["source"] = metadata.Source,
                ["sourceId"] = metadata.SourceId,
                ["releaseTitle"] = metadata.ReleaseTitle,
                ["discId"] = drive.TableOfContents.DiscId
            });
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

    private void ShowStoreWorksSwitch_Toggled(object sender, RoutedEventArgs e)
    {
        _showStoreWorks = ShowStoreWorksSwitch.IsOn;
        ApplyLibraryFilters(selectFirstIfNeeded: true);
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
        var filtered = _works
            .Where(work => _showStoreWorks || !IsStoreSourceWork(work))
            .Where(work => MatchesSearch(work, query))
            .Where(work => MatchesSmartCollection(work, smartCollection));

        filtered = ApplyLibrarySort(filtered, sortMode);

        var SelectedWork = _SelectedWork;
        _visibleWorks.Clear();
        foreach (var work in filtered)
        {
            _visibleWorks.Add(work);
        }

        SearchResultText.Text = $"{_visibleWorks.Count} 件";
        ClearSearchButton.IsEnabled = query.Length > 0;
        ClearSearchButton.Visibility = query.Length > 0 ? Visibility.Visible : Visibility.Collapsed;
        var isEmptyLibrary = _works.Count == 0;
        EmptyLibraryPanel.Visibility = isEmptyLibrary ? Visibility.Visible : Visibility.Collapsed;
        UpdateLibraryDensityLayout();

        if (_isWorkSelectionMode)
        {
            UpdateWorkSelectionToolbar();
            UpdateWorkTileSelectionVisuals();
            return;
        }

        if (SelectedWork is not null && _visibleWorks.Contains(SelectedWork))
        {
            RecentWorksView.SelectedItem = SelectedWork;
            return;
        }

        if (selectFirstIfNeeded)
        {
            SelectWork(_visibleWorks.FirstOrDefault());
        }
        else if (SelectedWork is not null && !_visibleWorks.Contains(SelectedWork))
        {
            SelectWork(null);
        }
    }

    private void UpdateLibraryDensityLayout()
    {
        LibraryTopRow.Height = new GridLength(1, GridUnitType.Star);
        SelectedPaneRow.Height = GridLength.Auto;
        LibraryItemsRow.Height = new GridLength(1, GridUnitType.Star);
    }

    private static string GetSelectedComboTag(ComboBox comboBox, string fallback)
    {
        return (comboBox.SelectedItem as ComboBoxItem)?.Tag?.ToString() ?? fallback;
    }

    private static bool MatchesSearch(LibraryWork work, string query)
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
            work.WorkTitle,
            work.WorkTitle,
            work.CreatorName,
            work.CreatorLine,
            work.Genre
        };
        fields.AddRange(work.Tags);
        fields.AddRange(work.SearchAliases);
        foreach (var creator in work.Creators)
        {
            fields.Add(creator.Name);
        }

        foreach (var track in work.Tracks)
        {
            fields.Add(track.Title);
            fields.Add(track.CreatorName);
            fields.AddRange(track.SearchAliases);
        }

        var searchable = CreateSearchableText(fields);
        return queryTokens.All(token => searchable.Contains(token, StringComparison.OrdinalIgnoreCase));
    }

    private static bool IsStoreSourceWork(LibraryWork work)
    {
        return string.Equals(work.SourceKind, "dlsite", StringComparison.OrdinalIgnoreCase) ||
            string.Equals(work.SourceKind, "dmm", StringComparison.OrdinalIgnoreCase);
    }

    private static bool MatchesSmartCollection(LibraryWork work, string smartCollection)
    {
        return smartCollection switch
        {
            "recent" => GetLastPlayedAt(work) is not null,
            "unplayed" => work.PlayCount == 0 && work.Tracks.All(track => track.PlayCount == 0),
            "in_progress" => IsInProgress(work),
            "frequent" => GetPlayCount(work) > 0,
            "favorites" => work.IsFavorite || work.Tracks.Any(track => track.IsFavorite),
            _ => true
        };
    }

    private static IEnumerable<LibraryWork> ApplyLibrarySort(IEnumerable<LibraryWork> works, string sortMode)
    {
        return sortMode switch
        {
            "last_played_desc" => works
                .OrderByDescending(work => GetLastPlayedAt(work) ?? DateTimeOffset.MinValue)
                .ThenBy(work => work.WorkTitle, StringComparer.CurrentCultureIgnoreCase),
            "work_title" => works
                .OrderBy(work => work.WorkTitle, StringComparer.CurrentCultureIgnoreCase)
                .ThenBy(work => work.CreatorName, StringComparer.CurrentCultureIgnoreCase),
            "work_title_desc" => works
                .OrderByDescending(work => work.WorkTitle, StringComparer.CurrentCultureIgnoreCase)
                .ThenBy(work => work.CreatorName, StringComparer.CurrentCultureIgnoreCase),
            "creator" => works
                .OrderBy(work => work.CreatorName, StringComparer.CurrentCultureIgnoreCase)
                .ThenBy(work => work.WorkTitle, StringComparer.CurrentCultureIgnoreCase),
            "duration_desc" => works
                .OrderByDescending(work => work.TotalDuration)
                .ThenBy(work => work.WorkTitle, StringComparer.CurrentCultureIgnoreCase),
            _ => works
                .OrderByDescending(work => work.ImportedAt)
                .ThenBy(work => work.WorkTitle, StringComparer.CurrentCultureIgnoreCase)
        };
    }

    private static DateTimeOffset? GetLastPlayedAt(LibraryWork work)
    {
        return new[] { work.LastPlayedAt }
            .Concat(work.Tracks.Select(track => track.LastPlayedAt))
            .Where(value => value is not null)
            .Max();
    }

    private static int GetPlayCount(LibraryWork work)
    {
        return work.PlayCount + work.Tracks.Sum(track => track.PlayCount);
    }

    private static bool IsInProgress(LibraryWork work)
    {
        if (work.PlaybackPositionSeconds > 0 && work.Tracks.Count > 0)
        {
            return true;
        }

        return work.Tracks.Any(track =>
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

    private static string CreateWorkStatsText(LibraryWork work)
    {
        var parts = new List<string>
        {
            $"{work.TrackCount} トラック / {work.TotalDurationText}"
        };

        if (work.IsFavorite)
        {
            parts.Add("お気に入り");
        }

        var playCount = GetPlayCount(work);
        if (playCount > 0)
        {
            parts.Add($"{playCount} 回再生");
        }

        if (IsInProgress(work))
        {
            parts.Add("途中まで");
        }

        return string.Join(" · ", parts);
    }

    private static bool HasMultipleDiscs(IEnumerable<LibraryTrack> tracks)
    {
        return tracks
            .Select(track => track.DiscNumber)
            .Distinct()
            .Skip(1)
            .Any();
    }

    private void SelectWork(LibraryWork? work)
    {
        if (work is not null && !_showStoreWorks && IsStoreSourceWork(work))
        {
            work = null;
        }

        _SelectedWork = work;
        RecentWorksView.SelectedItem = work;
        UpdateWorkTileSelectionVisuals();
        _leftTracks.Clear();
        _rightTracks.Clear();

        if (work is null)
        {
            if (_works.Count == 0)
            {
                SetWorkPaneOpen(isOpen: false);
            }

            SelectedWorkTitleText.Text = "ワークがありません";
            SelectedCreatorText.Text = "CDまたはローカルファイルからワークを作成";
            SelectedMetadataText.Text = "CD、音声、朗読、ASMR、オーディオブックも同じワークとして扱います。";
            SelectedWorkStatsText.Text = _works.Count == 0 ? "ライブラリは空です" : "ワークが選択されていません";
            SetSelectedWorkActionsVisible(false);
            PlayWorkButton.IsEnabled = false;
            FavoriteWorkButton.IsEnabled = false;
            AddWorkBookmarkButton.IsEnabled = false;
            ShowWorkBookmarksButton.IsEnabled = false;
            EditWorkMetadataButton.IsEnabled = false;
            WorkShuffleButton.IsEnabled = false;
            ShufflePlaybackButton.IsEnabled = false;
            EditCoverImageButton.IsEnabled = false;
            EditCoverImageButton.Visibility = Visibility.Collapsed;
            SelectedCoverHoverOverlay.Visibility = Visibility.Collapsed;
            SelectedCoverImage.Source = null;
            UpdateSelectedCoverFallback(null);
            UpdateIdleNowPlayingSummary();
            return;
        }

        SelectedWorkTitleText.Text = work.WorkTitle;
        SelectedCreatorText.Text = work.CreatorLine;
        SelectedMetadataText.Text = work.MetadataLine;
        SelectedWorkStatsText.Text = CreateWorkStatsText(work);
        SetSelectedWorkActionsVisible(true);
        PlayWorkButton.IsEnabled = work.Tracks.Count > 0;
        FavoriteWorkButton.IsEnabled = true;
        AddWorkBookmarkButton.IsEnabled = work.Tracks.Count > 0;
        ShowWorkBookmarksButton.IsEnabled = true;
        EditWorkMetadataButton.IsEnabled = true;
        WorkShuffleButton.IsEnabled = work.Tracks.Count > 0;
        ShufflePlaybackButton.IsEnabled = work.Tracks.Count > 0;
        EditCoverImageButton.IsEnabled = true;
        EditCoverImageButton.Visibility = Visibility.Collapsed;
        SelectedCoverHoverOverlay.Visibility = Visibility.Collapsed;
        SelectedCoverImage.Source = CreateBitmapImage(work.CoverAssetPath);
        UpdateSelectedCoverFallback(work);

        var showDiscNumber = HasMultipleDiscs(work.Tracks);
        foreach (var track in work.Tracks)
        {
            track.ShowDiscNumber = showDiscNumber;
        }

        var splitIndex = (int)Math.Ceiling(work.Tracks.Count / 2.0);
        foreach (var track in work.Tracks.Take(splitIndex))
        {
            _leftTracks.Add(track);
        }

        foreach (var track in work.Tracks.Skip(splitIndex))
        {
            _rightTracks.Add(track);
        }

        SetWorkPaneOpen(isOpen: true);
        UpdateIdleNowPlayingSummary();
    }

    private void RefreshStoreCoverDisplay(LibraryWork work, bool refreshList)
    {
        if (ReferenceEquals(_SelectedWork, work))
        {
            SelectedCoverImage.Source = CreateBitmapImage(work.CoverAssetPath);
            UpdateSelectedCoverFallback(work);
        }

        if (ReferenceEquals(_NowPlayingWork, work))
        {
            SetNowPlayingCoverImageSource(work.CoverAssetPath, force: true);
        }

        if (refreshList)
        {
            RefreshRecentWorkBindings();
        }
    }

    private void UpdateWorkTileSelectionVisuals()
    {
        foreach (var work in _visibleWorks)
        {
            if (RecentWorksView.ContainerFromItem(work) is GridViewItem container)
            {
                UpdateWorkTileSelectionVisual(container, work);
            }
        }
    }

    private void UpdateWorkTileSelectionVisual(GridViewItem container, LibraryWork work)
    {
        var isSelected = _isWorkSelectionMode
            ? RecentWorksView.SelectedItems.Contains(work)
            : ReferenceEquals(work, _SelectedWork);
        container.BorderBrush = isSelected
            ? GetThemeBrush("AccentFillColorDefaultBrush", Color.FromArgb(255, 76, 194, 255))
            : new SolidColorBrush(Microsoft.UI.Colors.Transparent);
        container.Background = isSelected
            ? new SolidColorBrush(Color.FromArgb(28, 76, 194, 255))
            : new SolidColorBrush(Microsoft.UI.Colors.Transparent);
    }

    private static Brush GetThemeBrush(string key, Color fallback)
    {
        return Application.Current.Resources.TryGetValue(key, out var value) && value is Brush brush
            ? brush
            : new SolidColorBrush(fallback);
    }

    private void SetSelectedWorkActionsVisible(bool isVisible)
    {
        var visibility = isVisible ? Visibility.Visible : Visibility.Collapsed;
        PlayWorkButton.Visibility = visibility;
        WorkShuffleButton.Visibility = visibility;
        FavoriteWorkButton.Visibility = visibility;
        AddWorkBookmarkButton.Visibility = visibility;
        ShowWorkBookmarksButton.Visibility = visibility;
        EditWorkMetadataButton.Visibility = visibility;
        CloseWorkPaneButton.Visibility = visibility;
    }

    private void UpdateSelectedCoverFallback(LibraryWork? work)
    {
        var hasCover = work is not null && !string.IsNullOrWhiteSpace(work.CoverAssetPath);
        var coverSize = hasCover ? 344 : 284;
        SelectedCoverFrame.Width = coverSize;
        SelectedCoverFrame.Height = coverSize;
        SelectedCoverFallback.Visibility = hasCover ? Visibility.Collapsed : Visibility.Visible;
        SelectedCoverInitialText.Text = work is null ? "ワーク" : LibraryWork.FormatWorkKind(work.WorkKind);
        SelectedCoverInitialText.FontSize = hasCover ? 48 : 42;
        SelectedCoverKindText.Text = "カバーなし";
    }

    private void SelectedCoverFrame_PointerEntered(object sender, PointerRoutedEventArgs e)
    {
        if (_SelectedWork is not null && EditCoverImageButton.IsEnabled)
        {
            SelectedCoverHoverOverlay.Visibility = Visibility.Visible;
            EditCoverImageButton.Visibility = Visibility.Visible;
        }
    }

    private void SelectedCoverFrame_PointerExited(object sender, PointerRoutedEventArgs e)
    {
        SelectedCoverHoverOverlay.Visibility = Visibility.Collapsed;
        EditCoverImageButton.Visibility = Visibility.Collapsed;
    }

    private async void EditCoverImageButton_Click(object sender, RoutedEventArgs e)
    {
        if (_SelectedWork is not { } work)
        {
            return;
        }

        if (sender is Control control)
        {
            control.IsEnabled = false;
        }

        try
        {
            await AppLog.OperationAsync("Edit cover image", () => ChangeWorkCoverImageAsync(work), WorkContext(work));
        }
        catch (Exception ex)
        {
            AppLog.Error("Edit cover image failed", ex, WorkContext(work));
            await ShowErrorAsync("カバー画像を変更できませんでした", ex.Message);
        }
        finally
        {
            if (sender is Control clickedControl)
            {
                clickedControl.IsEnabled = true;
            }
        }
    }

    private async Task ChangeWorkCoverImageAsync(LibraryWork work)
    {
        CoverArtImage? selectedCoverArt = null;
        DiscMetadata? selectedMetadata = null;
        var clipboardRequested = false;
        var metadataOptions = new ObservableCollection<MetadataOption>(CreateMetadataOptions([]));
        var searchBox = new TextBox
        {
            Text = work.WorkTitle,
            PlaceholderText = "ワーク名、品番、クリエイターで検索"
        };
        var searchButton = new Button
        {
            Content = "検索",
            MinWidth = 88
        };
        var searchProgress = new ProgressBar
        {
            Height = 3,
            IsIndeterminate = true,
            Visibility = Visibility.Collapsed
        };
        var statusText = new TextBlock
        {
            FontSize = 12,
            Text = "登録時と同じ候補検索からカバーを選べます。",
            TextWrapping = TextWrapping.Wrap
        };
        var metadataList = new ListView
        {
            Header = "メタデータ候補",
            ItemsSource = metadataOptions,
            ItemTemplate = CreateMetadataOptionTemplate(),
            SelectionMode = ListViewSelectionMode.Single,
            HorizontalAlignment = HorizontalAlignment.Stretch,
            VerticalAlignment = VerticalAlignment.Stretch
        };
        var coverBox = new ComboBox
        {
            Header = "カバー候補",
            ItemsSource = CreateCoverOptions([]),
            SelectedIndex = 0,
            HorizontalAlignment = HorizontalAlignment.Stretch
        };
        var coverPreviewImage = new Image
        {
            Stretch = Microsoft.UI.Xaml.Media.Stretch.UniformToFill
        };
        var coverPreviewStatusText = new TextBlock
        {
            FontSize = 12,
            Text = "カバー候補を選択してください",
            TextWrapping = TextWrapping.Wrap
        };
        var applyMetadataCheckBox = new CheckBox
        {
            Content = "ワーク名とクリエイターもこの候補で更新",
            IsChecked = true,
            Margin = new Thickness(0, 2, 0, 0)
        };
        var clipboardButton = new Button
        {
            Content = "クリップボードから貼り付け",
            HorizontalAlignment = HorizontalAlignment.Stretch
        };
        ToolTipService.SetToolTip(clipboardButton, "クリップボードにある画像をカバーとして設定");
        ContentDialog? dialog = null;
        var dialogIsOpen = false;
        var suppressMetadataSelectionChanged = false;

        void UpdateCoverPreview(CoverArtImage? coverArt)
        {
            selectedCoverArt = coverArt;
            coverPreviewImage.Source = coverArt is null
                ? null
                : new BitmapImage(coverArt.PreferredDisplayUri);
            coverPreviewStatusText.Text = coverArt is null
                ? "カバー候補を選択してください"
                : $"{string.Join(", ", coverArt.Types.DefaultIfEmpty("画像"))} · {coverArt.PreferredDisplayUri.Host}";
            if (dialog is not null)
            {
                dialog.IsPrimaryButtonEnabled = coverArt is not null;
            }
        }

        async Task ApplyMetadataOptionAsync(MetadataOption option)
        {
            selectedMetadata = option.Metadata;
            UpdateCoverPreview(null);
            if (option.Metadata is null)
            {
                applyMetadataCheckBox.IsEnabled = false;
                applyMetadataCheckBox.IsChecked = false;
                coverBox.ItemsSource = CreateCoverOptions([]);
                coverBox.SelectedIndex = 0;
                return;
            }

            applyMetadataCheckBox.IsEnabled = true;
            applyMetadataCheckBox.IsChecked = true;
            coverPreviewStatusText.Text = "カバー候補を取得中";
            await RefreshCoverOptionsAsync(option.Metadata, coverBox, cover =>
            {
                if (dialogIsOpen)
                {
                    UpdateCoverPreview(cover);
                }
            }, () => dialogIsOpen);
        }

        async Task SearchAsync()
        {
            var keyword = searchBox.Text.Trim();
            if (keyword.Length == 0)
            {
                statusText.Text = "検索キーワードを入力してください。";
                return;
            }

            searchButton.IsEnabled = false;
            metadataList.IsEnabled = false;
            searchProgress.Visibility = Visibility.Visible;
            statusText.Text = "候補を検索中";
            try
            {
                var progress = new Progress<string>(phase => statusText.Text = phase);
                var candidates = await SearchExternalMetadataCandidatesForWorkAsync(work, keyword, progress);
                if (!dialogIsOpen)
                {
                    return;
                }

                metadataOptions.Clear();
                foreach (var option in CreateMetadataOptions(candidates))
                {
                    metadataOptions.Add(option);
                }

                var selectedOption = SelectDefaultMetadataOption(metadataOptions);
                try
                {
                    suppressMetadataSelectionChanged = true;
                    metadataList.SelectedItem = selectedOption;
                }
                finally
                {
                    suppressMetadataSelectionChanged = false;
                }

                metadataList.ScrollIntoView(selectedOption);
                await ApplyMetadataOptionAsync(selectedOption);
                statusText.Text = candidates.Count == 0
                    ? "候補は見つかりませんでした。キーワードを変えて検索できます。"
                    : $"{candidates.Count} 件の候補を読み込みました。";
            }
            catch (Exception ex)
            {
                AppLog.Error("Cover metadata search failed", ex, WorkContext(work));
                statusText.Text = $"検索に失敗しました: {ex.Message}";
            }
            finally
            {
                searchProgress.Visibility = Visibility.Collapsed;
                searchButton.IsEnabled = true;
                metadataList.IsEnabled = true;
            }
        }

        metadataList.SelectionChanged += async (_, _) =>
        {
            try
            {
                if (suppressMetadataSelectionChanged)
                {
                    return;
                }

                if (metadataList.SelectedItem is MetadataOption option)
                {
                    await ApplyMetadataOptionAsync(option);
                }
            }
            catch (Exception ex)
            {
                AppLog.Error("Cover metadata selection failed", ex, WorkContext(work));
            }
        };
        coverBox.SelectionChanged += (_, _) =>
        {
            UpdateCoverPreview(coverBox.SelectedItem is CoverOption option ? option.Image : null);
        };
        searchBox.KeyDown += async (_, args) =>
        {
            try
            {
                if (args.Key != Windows.System.VirtualKey.Enter)
                {
                    return;
                }

                args.Handled = true;
                await SearchAsync();
            }
            catch (Exception ex)
            {
                AppLog.Error("Cover metadata search key handler failed", ex, WorkContext(work));
            }
        };
        searchButton.Click += async (_, _) =>
        {
            try
            {
                await SearchAsync();
            }
            catch (Exception ex)
            {
                AppLog.Error("Cover metadata search button handler failed", ex, WorkContext(work));
            }
        };

        var availableWidth = ActualWidth > 0 ? ActualWidth : 1100;
        var availableHeight = ActualHeight > 0 ? ActualHeight : 720;
        var dialogWidth = Math.Min(Math.Max(availableWidth - 120, 720), 1040);
        var dialogHeight = Math.Min(Math.Max(availableHeight - 120, 500), 780);
        var contentWidth = Math.Max(640, dialogWidth - 48);
        var contentHeight = Math.Max(390, dialogHeight - 132);

        var content = new Grid
        {
            Width = contentWidth,
            Height = contentHeight,
            RowSpacing = 12
        };
        content.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        content.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });

        var searchGrid = new Grid { ColumnSpacing = 8 };
        searchGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        searchGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        searchGrid.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        searchGrid.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        searchGrid.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        searchGrid.Children.Add(searchBox);
        Grid.SetColumn(searchButton, 1);
        searchGrid.Children.Add(searchButton);
        Grid.SetRow(searchProgress, 1);
        Grid.SetColumnSpan(searchProgress, 2);
        searchGrid.Children.Add(searchProgress);
        Grid.SetRow(statusText, 2);
        Grid.SetColumnSpan(statusText, 2);
        searchGrid.Children.Add(statusText);
        content.Children.Add(searchGrid);

        var mainGrid = new Grid { ColumnSpacing = 18 };
        Grid.SetRow(mainGrid, 1);
        mainGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        mainGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(280) });
        mainGrid.Children.Add(metadataList);

        var coverPanel = new Grid { RowSpacing = 8 };
        coverPanel.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        coverPanel.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        coverPanel.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        var coverFrame = new Border
        {
            Width = 260,
            Height = 260,
            Background = new SolidColorBrush(Color.FromArgb(255, 35, 43, 46)),
            BorderBrush = new SolidColorBrush(Color.FromArgb(255, 82, 89, 92)),
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(6),
            Child = new Grid
            {
                Children =
                {
                    new FontIcon
                    {
                        FontSize = 96,
                        Glyph = "\uE8D6",
                        Foreground = new SolidColorBrush(Color.FromArgb(160, 255, 255, 255))
                    },
                    coverPreviewImage
                }
            }
        };
        coverPanel.Children.Add(coverFrame);
        Grid.SetRow(coverPreviewStatusText, 1);
        coverPanel.Children.Add(coverPreviewStatusText);
        Grid.SetRow(coverBox, 2);
        coverPanel.Children.Add(coverBox);
        Grid.SetRow(applyMetadataCheckBox, 3);
        coverPanel.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        coverPanel.Children.Add(applyMetadataCheckBox);
        Grid.SetRow(clipboardButton, 4);
        coverPanel.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        coverPanel.Children.Add(clipboardButton);
        Grid.SetColumn(coverPanel, 1);
        mainGrid.Children.Add(coverPanel);
        content.Children.Add(mainGrid);

        dialog = new ContentDialog
        {
            XamlRoot = XamlRoot,
            Title = "カバー画像を変更",
            Content = content,
            PrimaryButtonText = "このカバーを設定",
            SecondaryButtonText = "ローカル画像",
            CloseButtonText = "キャンセル",
            DefaultButton = ContentDialogButton.None,
            IsPrimaryButtonEnabled = false,
            MinWidth = dialogWidth,
            MaxWidth = dialogWidth
        };
        dialog.Translation = new Vector3((float)Math.Max(0, (availableWidth - dialogWidth) / 2), 0, 0);
        dialog.Resources["ContentDialogMinWidth"] = dialogWidth;
        dialog.Resources["ContentDialogMaxWidth"] = dialogWidth;
        dialog.Resources["ContentDialogMaxHeight"] = dialogHeight;
        dialog.Opened += async (_, _) =>
        {
            try
            {
                dialogIsOpen = true;
                await SearchAsync();
            }
            catch (Exception ex)
            {
                AppLog.Error("Cover dialog initial search failed", ex, WorkContext(work));
                statusText.Text = $"候補の読み込みに失敗しました: {ex.Message}";
            }
        };
        dialog.Closed += (_, _) =>
        {
            dialogIsOpen = false;
        };
        clipboardButton.Click += (_, _) =>
        {
            clipboardRequested = true;
            dialog?.Hide();
        };

        var result = await dialog.ShowAsync();
        if (clipboardRequested)
        {
            await ChangeWorkCoverImageFromClipboardAsync(work);
            return;
        }

        if (result == ContentDialogResult.Secondary)
        {
            await ChangeWorkCoverImageFromLocalFileAsync(work);
            return;
        }

        if (result == ContentDialogResult.Primary && selectedCoverArt is not null)
        {
            var metadataToApply = applyMetadataCheckBox.IsChecked == true ? selectedMetadata : null;
            await ChangeWorkCoverImageFromCandidateAsync(work, selectedCoverArt, metadataToApply);
        }
    }

    private async Task ChangeWorkCoverImageFromLocalFileAsync(LibraryWork work)
    {
        var picker = new FileOpenPicker
        {
            SuggestedStartLocation = PickerLocationId.PicturesLibrary
        };
        picker.FileTypeFilter.Add(".jpg");
        picker.FileTypeFilter.Add(".jpeg");
        picker.FileTypeFilter.Add(".png");
        picker.FileTypeFilter.Add(".webp");
        InitializePicker(picker);

        var file = await picker.PickSingleFileAsync();
        if (file is null)
        {
            return;
        }

        await SaveWorkCoverImageFromPathAsync(work, file.Path);
    }

    private async Task ChangeWorkCoverImageFromClipboardAsync(LibraryWork work)
    {
        var clipboard = Clipboard.GetContent();
        if (!clipboard.Contains(StandardDataFormats.Bitmap))
        {
            await ShowMessageAsync(
                "カバー画像を貼り付けられません",
                "クリップボードに画像がありません。画像をコピーしてからもう一度実行してください。");
            return;
        }

        string? tempDirectory = null;
        try
        {
            SetStatus("クリップボード画像を読み込み中");
            var bitmapReference = await clipboard.GetBitmapAsync();
            if (bitmapReference is null)
            {
                throw new InvalidOperationException("クリップボードの画像を読み込めませんでした。");
            }

            tempDirectory = Path.Combine(Path.GetTempPath(), "Audixa", "cover-edit", Guid.NewGuid().ToString("n"));
            Directory.CreateDirectory(tempDirectory);
            var sourcePath = Path.Combine(tempDirectory, "clipboard.png");

            BitmapDecoder decoder;
            Windows.Graphics.Imaging.PixelDataProvider pixelData;
            using (var inputStream = await bitmapReference.OpenReadAsync())
            {
                decoder = await BitmapDecoder.CreateAsync(inputStream);
                pixelData = await decoder.GetPixelDataAsync();
            }

            var tempFolder = await StorageFolder.GetFolderFromPathAsync(tempDirectory);
            var outputFile = await tempFolder.CreateFileAsync(
                Path.GetFileName(sourcePath),
                CreationCollisionOption.ReplaceExisting);
            using (var outputStream = await outputFile.OpenAsync(FileAccessMode.ReadWrite))
            {
                var encoder = await BitmapEncoder.CreateAsync(BitmapEncoder.PngEncoderId, outputStream);
                encoder.SetPixelData(
                    decoder.BitmapPixelFormat,
                    decoder.BitmapAlphaMode,
                    decoder.PixelWidth,
                    decoder.PixelHeight,
                    decoder.DpiX,
                    decoder.DpiY,
                    pixelData.DetachPixelData());
                await encoder.FlushAsync();
            }

            await SaveWorkCoverImageFromPathAsync(work, sourcePath);
        }
        finally
        {
            if (tempDirectory is not null && Directory.Exists(tempDirectory))
            {
                try
                {
                    Directory.Delete(tempDirectory, recursive: true);
                }
                catch (Exception ex)
                {
                    AppLog.Warn("Failed to delete clipboard cover edit temp directory", ex, new Dictionary<string, object?>
                    {
                        ["workId"] = work.Id,
                        ["tempDirectory"] = tempDirectory
                    });
                }
            }
        }
    }

    private async Task ChangeWorkCoverImageFromCandidateAsync(
        LibraryWork work,
        CoverArtImage coverArt,
        DiscMetadata? metadataToApply)
    {
        string? tempDirectory = null;
        try
        {
            SetStatus("カバー画像を取得中");
            tempDirectory = Path.Combine(Path.GetTempPath(), "Audixa", "cover-edit", Guid.NewGuid().ToString("n"));
            var downloadedPath = await _coverArtService.DownloadPreferredAsync(coverArt, tempDirectory);
            await SaveWorkCoverImageFromPathAsync(work, downloadedPath, metadataToApply);
        }
        finally
        {
            if (tempDirectory is not null && Directory.Exists(tempDirectory))
            {
                try
                {
                    Directory.Delete(tempDirectory, recursive: true);
                }
                catch (Exception ex)
                {
                    AppLog.Warn("Failed to delete cover edit temp directory", ex, new Dictionary<string, object?>
                    {
                        ["workId"] = work.Id,
                        ["tempDirectory"] = tempDirectory
                    });
                }
            }
        }
    }

    private async Task SaveWorkCoverImageFromPathAsync(
        LibraryWork work,
        string sourcePath,
        DiscMetadata? metadataToApply = null)
    {
        var originalCoverPath = work.CoverAssetPath;
        var originalWorkTitle = work.WorkTitle;
        var originalCreatorName = work.CreatorName;
        var originalCreators = work.Creators
            .Select(creator => new LibraryCreator
            {
                Id = creator.Id,
                Name = creator.Name
            })
            .ToList();
        LibraryAsset? addedAsset = null;
        string? copiedCoverPath = null;

        try
        {
            var workDirectory = _libraryStore.CreateWorkDirectory(work.Id);
            var nextCoverIndex = work.Assets.Count(asset => asset.Kind == "cover_image") + 1;
            copiedCoverPath = CopyImportAsset(sourcePath, workDirectory, "cover_image", nextCoverIndex);
            addedAsset = LocalAssetFactory.Create(work, copiedCoverPath, "cover_image", nextCoverIndex);
            work.Assets.Add(addedAsset);
            work.CoverAssetPath = copiedCoverPath;
            if (metadataToApply is not null)
            {
                ApplyCoverMetadata(work, metadataToApply);
            }

            await _libraryStore.SaveAsync(_works);
            ClearCachedCoverImage(originalCoverPath);
            ClearCachedCoverImage(copiedCoverPath);
            ApplyLibraryFilters(selectFirstIfNeeded: false);
            RefreshRecentWorkBindings();
            SelectWork(work);
            if (ReferenceEquals(_NowPlayingWork, work))
            {
                SetNowPlayingCoverImageSource(work.CoverAssetPath, force: true);
            }

            SetStatus("カバー画像を変更しました");
        }
        catch (Exception ex)
        {
            work.CoverAssetPath = originalCoverPath;
            work.WorkTitle = originalWorkTitle;
            work.CreatorName = originalCreatorName;
            work.Creators = new ObservableCollection<LibraryCreator>(originalCreators);
            if (addedAsset is not null)
            {
                work.Assets.Remove(addedAsset);
            }

            if (!string.IsNullOrWhiteSpace(copiedCoverPath) && File.Exists(copiedCoverPath))
            {
                File.Delete(copiedCoverPath);
            }

            SelectWork(work);
            await ShowErrorAsync("カバー画像を変更できませんでした", ex.Message);
        }
    }

    private static void ApplyCoverMetadata(LibraryWork work, DiscMetadata metadata)
    {
        if (!string.IsNullOrWhiteSpace(metadata.WorkTitle))
        {
            work.WorkTitle = metadata.WorkTitle.Trim();
        }

        var creatorName = metadata.CreatorName.Trim();
        if (!string.IsNullOrWhiteSpace(creatorName))
        {
            work.CreatorName = creatorName;
            work.Creators = new ObservableCollection<LibraryCreator>(
                creatorName.Split('/', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries)
                    .Select(name => new LibraryCreator { Name = name })
                    .DefaultIfEmpty(new LibraryCreator { Name = creatorName }));
        }
    }

    private async void EditWorkMetadataButton_Click(object sender, RoutedEventArgs e)
    {
        if (_SelectedWork is not null)
        {
            await RunUiOperationAsync(
                "Edit selected Work metadata",
                () => ShowWorkMetadataEditorAsync(_SelectedWork),
                WorkContext(_SelectedWork),
                showError: true);
        }
    }

    private async void EditWorkMetadataMenuItem_Click(object sender, RoutedEventArgs e)
    {
        if (sender is MenuFlyoutItem { Tag: LibraryWork work })
        {
            await RunUiOperationAsync(
                "Edit Work metadata menu",
                () => ShowWorkMetadataEditorAsync(work),
                WorkContext(work),
                showError: true);
        }
    }

    private async void FavoriteWorkButton_Click(object sender, RoutedEventArgs e)
    {
        if (_SelectedWork is null)
        {
            return;
        }

        await RunUiOperationAsync("Toggle Work favorite", async () =>
        {
            _SelectedWork.IsFavorite = !_SelectedWork.IsFavorite;
            await SaveLibraryStateAsync();
            SelectWork(_SelectedWork);
            ApplyLibraryFilters(selectFirstIfNeeded: false);
        }, WorkContext(_SelectedWork), showError: true);
    }

    private async void FavoriteTrackMenuItem_Click(object sender, RoutedEventArgs e)
    {
        if (sender is not MenuFlyoutItem { Tag: LibraryTrack track })
        {
            return;
        }

        var work = FindWorkForTrack(track);
        await RunUiOperationAsync("Toggle Track favorite", async () =>
        {
            track.IsFavorite = !track.IsFavorite;
            await SaveLibraryStateAsync();
            SelectWork(work ?? _SelectedWork);
            ApplyLibraryFilters(selectFirstIfNeeded: false);
        }, TrackContext(track, work), showError: true);
    }

    private async void SkipTrackMenuItem_Click(object sender, RoutedEventArgs e)
    {
        if (sender is not MenuFlyoutItem { Tag: LibraryTrack track })
        {
            return;
        }

        var work = FindWorkForTrack(track);
        await RunUiOperationAsync("Skip Track", async () =>
        {
            track.SkipCount++;
            track.LastSkippedAt = DateTimeOffset.Now;
            track.PlaybackHistory.Insert(0, new LibraryPlaybackEvent
            {
                TrackId = track.Id,
                PositionSeconds = track.PlaybackPositionSeconds,
                Kind = "skip"
            });

            if (work is not null)
            {
                work.SkipCount++;
                work.LastSkippedAt = DateTimeOffset.Now;
                work.PlaybackHistory.Insert(0, new LibraryPlaybackEvent
                {
                    TrackId = track.Id,
                    PositionSeconds = track.PlaybackPositionSeconds,
                    Kind = "skip"
                });
            }

            await SaveLibraryStateAsync();
            SetStatus("スキップ履歴を記録しました");
            SelectWork(work ?? _SelectedWork);
        }, TrackContext(track, work), showError: true);
    }

    private async void AddBookmarkMenuItem_Click(object sender, RoutedEventArgs e)
    {
        if (sender is MenuFlyoutItem { Tag: LibraryTrack track })
        {
            await RunUiOperationAsync(
                "Add Track bookmark",
                () => AddBookmarkAsync(track),
                TrackContext(track, FindWorkForTrack(track)),
                showError: true);
        }
    }

    private async void AddWorkBookmarkButton_Click(object sender, RoutedEventArgs e)
    {
        var track = _nowPlayingTrack is not null && ReferenceEquals(_NowPlayingWork, _SelectedWork)
            ? _nowPlayingTrack
            : _SelectedWork?.Tracks.FirstOrDefault();
        if (track is not null)
        {
            await RunUiOperationAsync(
                "Add Work bookmark",
                () => AddBookmarkAsync(track),
                TrackContext(track, FindWorkForTrack(track)),
                showError: true);
        }
    }

    private async void ShowTrackBookmarksMenuItem_Click(object sender, RoutedEventArgs e)
    {
        if (sender is MenuFlyoutItem { Tag: LibraryTrack track })
        {
            var work = FindWorkForTrack(track);
            await RunUiOperationAsync(
                "Show Track bookmarks",
                () => ShowBookmarksAsync(work, track),
                TrackContext(track, work),
                showError: true);
        }
    }

    private async void ShowWorkBookmarksButton_Click(object sender, RoutedEventArgs e)
    {
        await RunUiOperationAsync(
            "Show Work bookmarks",
            () => ShowBookmarksAsync(_SelectedWork, null),
            WorkContext(_SelectedWork),
            showError: true);
    }

    private async Task AddBookmarkAsync(LibraryTrack track)
    {
        var work = FindWorkForTrack(track);
        var position = ReferenceEquals(track, _nowPlayingTrack)
            ? CurrentPlaybackPositionSeconds()
            : Math.Max(0, track.PlaybackPositionSeconds);

        var bookmark = new LibraryBookmark
        {
            TrackId = track.Id,
            PositionSeconds = position,
            Title = $"{track.Title} {FormatDurationText(position)}"
        };
        track.Bookmarks.Add(bookmark);
        work?.Bookmarks.Add(bookmark);

        await SaveLibraryStateAsync();
        SetStatus("ブックマークを保存しました");
    }

    private async Task ShowBookmarksAsync(LibraryWork? work, LibraryTrack? track)
    {
        if (work is null)
        {
            return;
        }

        var bookmarkList = new StackPanel { Spacing = 6 };
        IEnumerable<LibraryBookmark> bookmarks = track is null ? work.Bookmarks : track.Bookmarks;

        foreach (var bookmark in bookmarks.OrderBy(item => item.PositionSeconds))
        {
            bookmarkList.Children.Add(CreateBookmarkRow(bookmark));
        }

        if (bookmarkList.Children.Count == 0)
        {
            bookmarkList.Children.Add(new TextBlock
            {
                Text = "ブックマークはまだありません",
                FontWeight = Microsoft.UI.Text.FontWeights.SemiBold
            });
            bookmarkList.Children.Add(new TextBlock
            {
                Text = "再生位置を保存するとここに表示されます。",
                FontSize = 12,
                Opacity = 0.78,
                TextWrapping = TextWrapping.Wrap
            });
        }

        var dialog = new ContentDialog
        {
            XamlRoot = XamlRoot,
            Title = "ブックマーク",
            Content = new ScrollViewer
            {
                Width = 320,
                MaxHeight = 220,
                HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled,
                VerticalScrollBarVisibility = ScrollBarVisibility.Auto,
                Content = bookmarkList
            },
            CloseButtonText = "閉じる"
        };
        await dialog.ShowAsync();
    }

    private static UIElement CreateBookmarkRow(LibraryBookmark bookmark)
    {
        var row = new Grid
        {
            ColumnSpacing = 8,
            Padding = new Thickness(0)
        };
        row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        row.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });

        var icon = new FontIcon
        {
            Glyph = "\uE8A5",
            FontSize = 13,
            Opacity = 0.78,
            VerticalAlignment = VerticalAlignment.Center
        };
        Grid.SetColumn(icon, 0);
        row.Children.Add(icon);

        var timeText = new TextBlock
        {
            MinWidth = 42,
            Text = FormatDurationText(bookmark.PositionSeconds),
            FontWeight = Microsoft.UI.Text.FontWeights.SemiBold,
            VerticalAlignment = VerticalAlignment.Center
        };
        Grid.SetColumn(timeText, 1);
        row.Children.Add(timeText);

        var titleText = new TextBlock
        {
            Text = bookmark.Title,
            Foreground = (Microsoft.UI.Xaml.Media.Brush)Application.Current.Resources["TextFillColorSecondaryBrush"],
            TextTrimming = TextTrimming.CharacterEllipsis,
            VerticalAlignment = VerticalAlignment.Center
        };
        Grid.SetColumn(titleText, 2);
        row.Children.Add(titleText);

        return row;
    }

    private async Task ShowMergeSelectedWorksDialogAsync(IReadOnlyList<LibraryWork> selectedWorks)
    {
        if (selectedWorks.Count < 2)
        {
            await ShowMessageAsync("Workを結合できません", "Workを2件以上選択してください。");
            return;
        }

        var orderedWorks = selectedWorks
            .OrderBy(work => work.ImportedAt)
            .ThenBy(work => _works.IndexOf(work))
            .ToList();
        var target = orderedWorks[0];
        var content = new StackPanel
        {
            Spacing = 12
        };
        content.Children.Add(new TextBlock
        {
            Text = $"{orderedWorks.Count}件のWorkを1件に結合します。代表Workには最初に取り込まれたWorkを使用します。曲番号が重複する場合は結合できません。",
            TextWrapping = TextWrapping.WrapWholeWords
        });

        foreach (var work in orderedWorks)
        {
            var candidateContent = new StackPanel
            {
                Spacing = 2
            };
            candidateContent.Children.Add(new TextBlock
            {
                Text = ReferenceEquals(work, target) ? $"代表: {work.WorkTitle}" : work.WorkTitle,
                FontWeight = Microsoft.UI.Text.FontWeights.SemiBold,
                TextTrimming = TextTrimming.CharacterEllipsis
            });
            candidateContent.Children.Add(new TextBlock
            {
                Text = CreateMergeWorkSummary(work),
                FontSize = 12,
                Foreground = (Brush)Application.Current.Resources["TextFillColorSecondaryBrush"],
                TextWrapping = TextWrapping.WrapWholeWords
            });
            content.Children.Add(candidateContent);
        }

        var result = await ShowAppDialogAsync(
            "選択したWorkを結合",
            new ScrollViewer
            {
                MaxHeight = Math.Min(Math.Max(ActualHeight - 220, 360), 620),
                HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled,
                VerticalScrollBarVisibility = ScrollBarVisibility.Auto,
                Content = content
            },
            "統合する",
            "",
            "キャンセル",
            620);
        if (result != AppDialogResult.Primary)
        {
            return;
        }

        await MergeWorksAsync(target, orderedWorks.Skip(1).ToList());
    }

    private static string CreateMergeWorkSummary(LibraryWork work)
    {
        var discSummary = work.Tracks
            .GroupBy(track => track.DiscNumber)
            .OrderBy(group => group.Key)
            .Select(group => $"DISC {group.Key}: {group.Count()}曲 / {FormatDurationText(group.Sum(track => track.DurationSeconds))}");
        return $"{string.Join(" · ", discSummary)} · {work.CreatorLine} · {work.ImportedAt:yyyy/MM/dd HH:mm}";
    }

    private async Task MergeWorksAsync(LibraryWork target, IReadOnlyList<LibraryWork> sources)
    {
        var sourceList = sources
            .Where(work => !ReferenceEquals(work, target))
            .DistinctBy(work => work.Id, StringComparer.OrdinalIgnoreCase)
            .ToList();
        if (sourceList.Count == 0)
        {
            return;
        }

        if (_isWorkSelectionMode)
        {
            ExitWorkSelectionMode();
        }

        var selectedWorks = sourceList.Append(target).ToHashSet();
        if (_NowPlayingWork is not null && selectedWorks.Contains(_NowPlayingWork))
        {
            await ShowMessageAsync("結合できません", "再生中のWorkは停止してから結合してください。");
            return;
        }

        var originalWorks = _works.ToList();
        var merged = WorkMergeService.CreateMergedWork(target, sourceList);
        var targetIndex = _works.IndexOf(target);
        if (targetIndex < 0)
        {
            return;
        }

        var librarySaved = false;
        try
        {
            _works[targetIndex] = merged;
            foreach (var source in sourceList)
            {
                _works.Remove(source);
            }

            await _libraryStore.SaveAsync(_works);
            librarySaved = true;

            foreach (var source in sourceList)
            {
                await _libraryStore.MarkWorkDeletedAsync(source.Id);
            }

            ApplyLibraryFilters(selectFirstIfNeeded: false);
            UpdateLibrarySummary();
            SelectWork(merged);
            SetStatus($"{sourceList.Count + 1}件のWorkを結合しました");
            AppLog.Info("Works merged", new Dictionary<string, object?>
            {
                ["targetWorkId"] = target.Id,
                ["sourceWorkIds"] = string.Join(",", sourceList.Select(work => work.Id)),
                ["workTitle"] = merged.WorkTitle,
                ["trackCount"] = merged.Tracks.Count,
                ["discCount"] = merged.Tracks.Select(track => track.DiscNumber).Distinct().Count()
            });
        }
        catch (Exception ex)
        {
            if (!librarySaved)
            {
                _works.Clear();
                foreach (var work in originalWorks)
                {
                    _works.Add(work);
                }

                ApplyLibraryFilters(selectFirstIfNeeded: false);
                UpdateLibrarySummary();
                SelectWork(target);
            }

            AppLog.Error("Works merge failed", ex, new Dictionary<string, object?>
            {
                ["targetWorkId"] = target.Id,
                ["sourceWorkIds"] = string.Join(",", sourceList.Select(work => work.Id)),
                ["workTitle"] = target.WorkTitle,
                ["librarySaved"] = librarySaved
            });
            await ShowErrorAsync(
                librarySaved ? "Workを結合しましたが削除同期の記録に失敗しました" : "Workを結合できませんでした",
                ex.Message);
        }
    }

    private async Task ShowWorkMetadataEditorAsync(LibraryWork work)
    {
        if (!_works.Contains(work))
        {
            return;
        }

        var originalWorkKind = work.WorkKind;
        var originalWorkTitle = work.WorkTitle;
        var originalCreatorName = work.CreatorName;
        var originalCreators = CloneCreators(work.Creators);
        var originalTags = work.Tags.ToList();
        var originalAliases = work.SearchAliases.ToList();

        var workTitleBox = new TextBox
        {
            Header = "ワーク名",
            Text = work.WorkTitle,
            PlaceholderText = "ワーク名",
            HorizontalAlignment = HorizontalAlignment.Stretch
        };
        var kindBox = new ComboBox
        {
            Header = "種別",
            ItemsSource = WorkKindOptions,
            SelectedItem = FindWorkKindOption(work.WorkKind),
            HorizontalAlignment = HorizontalAlignment.Stretch
        };
        var tagsBox = new TextBox
        {
            Header = "タグ",
            Text = FormatEditableTags(work.Tags),
            PlaceholderText = "カンマまたは改行で区切る"
        };
        var aliasesBox = new TextBox
        {
            Header = "検索語",
            Text = string.Join(", ", work.SearchAliases),
            PlaceholderText = "読み、別名"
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

        void AddCreatorRow(string name)
        {
            var nameBox = new TextBox
            {
                Header = "クリエイター",
                Text = name,
                PlaceholderText = "クリエイター名",
                HorizontalAlignment = HorizontalAlignment.Stretch
            };
            var removeButton = new Button
            {
                Width = 32,
                Height = 32,
                Padding = new Thickness(0),
                Background = new Microsoft.UI.Xaml.Media.SolidColorBrush(Microsoft.UI.Colors.Transparent),
                BorderThickness = new Thickness(0)
            };
            ToolTipService.SetToolTip(removeButton, "クリエイターを削除");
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
            var row = new CreatorEditorRow(rowPanel, nameBox);
            creatorRows.Add(row);
            creatorRowsPanel.Children.Add(rowPanel);

            removeButton.Click += (_, _) =>
            {
                if (creatorRows.Count <= 1)
                {
                    validationText.Text = "クリエイターは1件以上必要です。";
                    validationText.Visibility = Visibility.Visible;
                    return;
                }

                creatorRows.Remove(row);
                creatorRowsPanel.Children.Remove(rowPanel);
                validationText.Visibility = Visibility.Collapsed;
            };
        }

        var sourceCreators = work.Creators.Count == 0
            ? new List<LibraryCreator> { new() { Name = LibraryWork.FormatDisplayCreator(work.CreatorName) } }
            : work.Creators.ToList();
        foreach (var creator in sourceCreators)
        {
            AddCreatorRow(LibraryWork.FormatDisplayCreator(creator.Name));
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
            Text = "追加"
        });
        addCreatorButton.Content = addCreatorContent;
        addCreatorButton.Click += (_, _) =>
        {
            AddCreatorRow("");
        };

        var contentPanel = new StackPanel { Spacing = 14 };
        contentPanel.Children.Add(workTitleBox);
        contentPanel.Children.Add(kindBox);
        contentPanel.Children.Add(creatorRowsPanel);
        contentPanel.Children.Add(addCreatorButton);
        contentPanel.Children.Add(tagsBox);
        contentPanel.Children.Add(aliasesBox);
        contentPanel.Children.Add(validationText);

        var dialog = new ContentDialog
        {
            XamlRoot = XamlRoot,
            Title = "ワーク編集",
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
            if (string.IsNullOrWhiteSpace(workTitleBox.Text))
            {
                validationText.Text = "ワーク名を入力してください。";
                validationText.Visibility = Visibility.Visible;
                args.Cancel = true;
                return;
            }

            var creators = ReadCreatorRows(creatorRows).ToList();
            if (creators.Count == 0)
            {
                validationText.Text = "クリエイター名を1件以上入力してください。";
                validationText.Visibility = Visibility.Visible;
                args.Cancel = true;
                return;
            }

        };

        var result = await dialog.ShowAsync();
        if (result != ContentDialogResult.Primary)
        {
            return;
        }

        work.WorkTitle = workTitleBox.Text.Trim();
        work.WorkKind = (kindBox.SelectedItem as WorkKindOption)?.Value ?? "other";
        work.Creators = new ObservableCollection<LibraryCreator>(ReadCreatorRows(creatorRows));
        work.CreatorName = string.Join(" / ", work.Creators.Select(creator => creator.Name));
        work.Tags = new ObservableCollection<string>(ParseEditableTags(tagsBox.Text));
        work.SearchAliases = new ObservableCollection<string>(ParseTags(aliasesBox.Text));

        try
        {
            await _libraryStore.SaveAsync(_works);
            ApplyLibraryFilters(selectFirstIfNeeded: false);
            RefreshRecentWorkBindings();
            SelectWork(work);
            SetStatus("ワークを保存しました");
        }
        catch (Exception ex)
        {
            work.WorkTitle = originalWorkTitle;
            work.WorkKind = originalWorkKind;
            work.CreatorName = originalCreatorName;
            work.Creators = new ObservableCollection<LibraryCreator>(originalCreators);
            work.Tags = new ObservableCollection<string>(originalTags);
            work.SearchAliases = new ObservableCollection<string>(originalAliases);
            ApplyLibraryFilters(selectFirstIfNeeded: false);
            RefreshRecentWorkBindings();
            SelectWork(work);
            await ShowErrorAsync("ワークを保存できませんでした", ex.Message);
        }
    }

    private async Task ConfirmDeleteWorkAsync(LibraryWork work)
    {
        if (!_works.Contains(work))
        {
            return;
        }

        var stats = GetWorkDeleteStats(work);
        var deleteLocalAssetsCheckBox = new CheckBox
        {
            Content = "音声・画像も削除",
            Margin = new Thickness(0, 6, 0, 0)
        };
        var irreversibleText = new TextBlock
        {
            Text = "ファイルも含めて元に戻せません。",
            FontSize = 12,
            Opacity = 0.78,
            TextWrapping = TextWrapping.Wrap,
            Visibility = Visibility.Collapsed
        };
        var content = new StackPanel { Spacing = 8 };
        content.Children.Add(new TextBlock
        {
            Text = work.WorkTitle,
            FontSize = 16,
            FontWeight = Microsoft.UI.Text.FontWeights.SemiBold,
            TextWrapping = TextWrapping.Wrap
        });
        content.Children.Add(new TextBlock
        {
            Text = work.CreatorLine,
            Opacity = 0.78,
            TextWrapping = TextWrapping.Wrap
        });
        content.Children.Add(new TextBlock
        {
            Text = $"{work.TrackCount} トラック · {stats.AssetCount} ファイル · {stats.LocalFileSizeText}",
            FontSize = 12,
            Opacity = 0.78
        });
        content.Children.Add(deleteLocalAssetsCheckBox);
        content.Children.Add(irreversibleText);

        var dialog = new ContentDialog
        {
            XamlRoot = XamlRoot,
            Title = "ワークを削除",
            Content = content,
            PrimaryButtonText = "削除",
            CloseButtonText = "キャンセル",
            DefaultButton = ContentDialogButton.None,
            PrimaryButtonStyle = CreateDangerDialogButtonStyle()
        };

        deleteLocalAssetsCheckBox.Checked += (_, _) =>
        {
            irreversibleText.Visibility = Visibility.Visible;
            dialog.PrimaryButtonText = "完全削除";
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

        await DeleteWorkAsync(work, deleteLocalAssetsCheckBox.IsChecked == true);
    }

    private static Style CreateDangerDialogButtonStyle()
    {
        var style = new Style(typeof(Button));
        style.Setters.Add(new Setter(Control.BackgroundProperty, new SolidColorBrush(Color.FromArgb(255, 174, 45, 45))));
        style.Setters.Add(new Setter(Control.BorderBrushProperty, new SolidColorBrush(Color.FromArgb(255, 197, 68, 68))));
        style.Setters.Add(new Setter(Control.ForegroundProperty, new SolidColorBrush(Color.FromArgb(255, 255, 255, 255))));
        return style;
    }

    private async Task DeleteWorkAsync(LibraryWork work, bool deleteLocalAssets)
    {
        var index = _works.IndexOf(work);
        if (index < 0)
        {
            return;
        }

        var nextSelection = _works.ElementAtOrDefault(index + 1) ??
            _works.ElementAtOrDefault(index - 1);
        var wasSelected = ReferenceEquals(_SelectedWork, work);

        if (WorkIntersectsPlayQueue(work))
        {
            StopPlayback();
        }

        _works.RemoveAt(index);
        ApplyLibraryFilters(selectFirstIfNeeded: false);
        if (wasSelected)
        {
            SelectWork(nextSelection);
        }

        UpdateLibrarySummary();

        try
        {
            await _libraryStore.SaveAsync(_works);
            await _libraryStore.MarkWorkDeletedAsync(work.Id);
        }
        catch (Exception ex)
        {
            _works.Insert(Math.Min(index, _works.Count), work);
            ApplyLibraryFilters(selectFirstIfNeeded: false);
            if (wasSelected)
            {
                SelectWork(work);
            }

            UpdateLibrarySummary();
            await ShowErrorAsync("ワークを削除できませんでした", ex.Message);
            return;
        }

        if (deleteLocalAssets)
        {
            ClearPendingDeletedWork();
            try
            {
                DeleteLocalWorkAssets(work);
                SetStatus("ワークとローカルアセットを削除しました");
            }
            catch (Exception ex)
            {
                await ShowErrorAsync(
                    "ローカルアセットを削除できませんでした",
                    $"ライブラリからは削除しましたが、一部のファイルが残っている可能性があります。\n{ex.Message}");
            }

            return;
        }

        ShowWorkDeleteUndo(work, index);
    }

    private void ShowWorkDeleteUndo(LibraryWork work, int index)
    {
        ClearPendingDeletedWork();

        _PendingDeletedWork = new PendingDeletedWork(work, index);
        DeleteUndoInfoBar.Title = "削除しました";
        DeleteUndoInfoBar.Message = "";
        DeleteUndoInfoBar.IsOpen = true;

        _deleteUndoTimer = DispatcherQueue.CreateTimer();
        _deleteUndoTimer.Interval = TimeSpan.FromSeconds(30);
        _deleteUndoTimer.Tick += (_, _) =>
        {
            ClearPendingDeletedWork();
        };
        _deleteUndoTimer.Start();
    }

    private async void UndoDeleteButton_Click(object sender, RoutedEventArgs e)
    {
        if (_PendingDeletedWork is not { } pending ||
            _works.Any(work => work.Id == pending.Work.Id))
        {
            ClearPendingDeletedWork();
            return;
        }

        var insertIndex = Math.Min(pending.Index, _works.Count);
        _works.Insert(insertIndex, pending.Work);
        ApplyLibraryFilters(selectFirstIfNeeded: false);
        UpdateLibrarySummary();
        SelectWork(pending.Work);

        try
        {
            await _libraryStore.SaveAsync(_works);
            await _libraryStore.UnmarkWorkDeletedAsync(pending.Work.Id);
            ClearPendingDeletedWork();
            SetStatus("ワークを復元しました");
        }
        catch (Exception ex)
        {
            AppLog.Error("Undo Work delete failed", ex, WorkContext(pending.Work, new Dictionary<string, object?>
            {
                ["pendingIndex"] = pending.Index
            }));
            _works.Remove(pending.Work);
            ApplyLibraryFilters(selectFirstIfNeeded: false);
            UpdateLibrarySummary();
            SelectWork(_works.FirstOrDefault());
            await ShowErrorAsync("ワークを復元できませんでした", ex.Message);
        }
    }

    private void ClearPendingDeletedWork()
    {
        _deleteUndoTimer?.Stop();
        _deleteUndoTimer = null;
        _PendingDeletedWork = null;
        DeleteUndoInfoBar.IsOpen = false;
    }

    private void DeleteLocalWorkAssets(LibraryWork work)
    {
        if (string.IsNullOrWhiteSpace(work.Id))
        {
            return;
        }

        var WorksPath = Path.GetFullPath(_libraryStore.WorksPath);
        var workDirectory = Path.GetFullPath(_libraryStore.GetWorkDirectory(work.Id));
        if (!IsPathInsideDirectory(workDirectory, WorksPath) || !Directory.Exists(workDirectory))
        {
            return;
        }

        Directory.Delete(workDirectory, recursive: true);
    }

    private WorkDeleteStats GetWorkDeleteStats(LibraryWork work)
    {
        var assetPaths = EnumerateWorkAssetPaths(work).ToList();
        var localFileSize = assetPaths
            .Where(File.Exists)
            .Select(path => new FileInfo(path).Length)
            .Sum();
        return new WorkDeleteStats(assetPaths.Count, FormatByteSize(localFileSize));
    }

    private static IEnumerable<string> EnumerateWorkAssetPaths(LibraryWork work)
    {
        var paths = work.Tracks
            .Select(track => track.AssetPath)
            .Append(work.CoverAssetPath)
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

    private bool WorkIntersectsPlayQueue(LibraryWork work)
    {
        if (_playQueue.Count == 0)
        {
            return false;
        }

        var trackIds = work.Tracks.Select(track => track.Id).ToHashSet(StringComparer.OrdinalIgnoreCase);
        return _playQueue.Any(track => trackIds.Contains(track.Id));
    }

    private void StopPlayback()
    {
        SaveCurrentPlaybackPosition();
        PlayerElement.MediaPlayer.Pause();
        PlayerElement.MediaPlayer.Source = null;
        _NowPlayingWork = null;
        _nowPlayingTrack = null;
        _playQueue = [];
        _playQueueIndex = -1;
        _playbackPersistenceTicks = 0;
        UpdateIdleNowPlayingSummary();
    }

    private void UpdateIdleNowPlayingSummary()
    {
        if (PlayerElement.MediaPlayer.Source is not null)
        {
            return;
        }

        NowPlayingTitleText.Text = "停止中";
        if (_SelectedWork is { } work)
        {
            NowPlayingWorkText.Text = work.WorkTitle;
            SetNowPlayingCoverImageSource(work.CoverAssetPath);
            UpdateNowPlayingSourceLink(work);
        }
        else
        {
            NowPlayingWorkText.Text = _works.Count == 0 ? "ワークを追加" : "ワークを選択";
            SetNowPlayingCoverImageSource(null);
            UpdateNowPlayingSourceLink(null);
        }

        UpdatePlaybackUi();
    }

    private void PlayWorkButton_Click(object sender, RoutedEventArgs e)
    {
        if (_SelectedWork is { Tracks.Count: > 0 } work)
        {
            PlayQueue(work.Tracks.ToList(), 0);
        }
    }

    private void ShuffleButton_Click(object sender, RoutedEventArgs e)
    {
        if (_SelectedWork is null || _SelectedWork.Tracks.Count == 0)
        {
            return;
        }

        var shuffled = _SelectedWork.Tracks.OrderBy(_ => Random.Shared.Next()).ToList();
        PlayQueue(shuffled, 0);
    }

    private void TrackPlayButton_Click(object sender, RoutedEventArgs e)
    {
        if (sender is Button { Tag: LibraryTrack track })
        {
            PlayTrackFromTrack(track);
        }
    }

    private void TrackList_ItemClick(object sender, ItemClickEventArgs e)
    {
        if (e.ClickedItem is LibraryTrack track)
        {
            PlayTrackFromTrack(track);
        }
    }

    private void TrackTitleViewport_Loaded(object sender, RoutedEventArgs e)
    {
        if (sender is ScrollViewer viewport)
        {
            QueueTrackTitleAnimationUpdate(viewport);
        }
    }

    private void TrackTitleViewport_SizeChanged(object sender, SizeChangedEventArgs e)
    {
        if (sender is ScrollViewer viewport)
        {
            QueueTrackTitleAnimationUpdate(viewport);
        }
    }

    private void TrackTitleViewport_DataContextChanged(FrameworkElement sender, DataContextChangedEventArgs args)
    {
        if (sender is ScrollViewer viewport)
        {
            QueueTrackTitleAnimationUpdate(viewport);
        }
    }

    private void TrackTitleViewport_Unloaded(object sender, RoutedEventArgs e)
    {
        if (sender is ScrollViewer { Content: TextBlock titleText })
        {
            StopTrackTitleAnimation(titleText);
        }
    }

    private void QueueTrackTitleAnimationUpdate(ScrollViewer viewport)
    {
        DispatcherQueue.TryEnqueue(() => UpdateTrackTitleAnimation(viewport));
    }

    private void UpdateTrackTitleAnimation(ScrollViewer viewport)
    {
        if (viewport.Content is not TextBlock titleText || viewport.ActualWidth <= 0)
        {
            return;
        }

        StopTrackTitleAnimation(titleText);

        titleText.Width = double.NaN;
        titleText.Measure(new Size(double.PositiveInfinity, double.PositiveInfinity));
        var textWidth = titleText.DesiredSize.Width + TrackTitleLayoutPadding;
        var scrollDistance = Math.Max(0, textWidth - viewport.ActualWidth);
        if (scrollDistance <= 1)
        {
            titleText.Width = double.NaN;
            titleText.Opacity = 1;
            titleText.RenderTransform = new TranslateTransform();
            return;
        }

        titleText.Width = textWidth;
        var translate = new TranslateTransform();
        titleText.RenderTransform = translate;
        titleText.Opacity = 1;

        var animation = new TrackTitleAnimationState(
            viewport,
            titleText,
            translate,
            scrollDistance,
            TrackTitleScrollSpeedPixelsPerSecond,
            DispatcherQueue.CreateTimer());
        _trackTitleAnimations[titleText] = animation;
        animation.Start();
    }

    private void StopTrackTitleAnimation(TextBlock titleText)
    {
        if (_trackTitleAnimations.Remove(titleText, out var animation))
        {
            animation.Stop();
        }
    }

    private void PlayTrackFromTrack(LibraryTrack track)
    {
        var work = FindWorkForTrack(track);
        if (work is null)
        {
            PlayQueue([track], 0);
            return;
        }

        var startIndex = work.Tracks
            .ToList()
            .FindIndex(candidate => candidate.Id == track.Id);
        if (startIndex < 0 || startIndex >= work.Tracks.Count)
        {
            return;
        }

        PlayQueue(work.Tracks.Skip(startIndex).ToList(), 0);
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
        var enqueued = DispatcherQueue.TryEnqueue(() =>
        {
            try
            {
                CompleteCurrentPlaybackItem();
                if (_playQueueIndex + 1 >= _playQueue.Count)
                {
                    SetStatus("待機中");
                    UpdatePlaybackUi();
                    LogFireAndForget(SaveLibraryStateAsync(refreshLibraryView: true), "Save library state after media ended", TrackContext(_nowPlayingTrack, _NowPlayingWork));
                    return;
                }

                _playQueueIndex++;
                PlayCurrentQueueItem();
            }
            catch (Exception ex)
            {
                AppLog.Error("Media ended handler failed", ex, TrackContext(_nowPlayingTrack, _NowPlayingWork, new Dictionary<string, object?>
                {
                    ["playQueueIndex"] = _playQueueIndex,
                    ["playQueueCount"] = _playQueue.Count
                }));
            }
        });
        if (!enqueued)
        {
            AppLog.Error("Media ended handler enqueue failed", null, TrackContext(_nowPlayingTrack, _NowPlayingWork, new Dictionary<string, object?>
            {
                ["playQueueIndex"] = _playQueueIndex,
                ["playQueueCount"] = _playQueue.Count
            }));
        }
    }

    private void PlayCurrentQueueItem()
    {
        if (_playQueueIndex < 0 || _playQueueIndex >= _playQueue.Count)
        {
            return;
        }

        var track = _playQueue[_playQueueIndex];
        var work = FindWorkForTrack(track);
        if (!File.Exists(track.AssetPath))
        {
            AppLog.Error("Track Asset file missing for playback", null, TrackContext(track, work));
            LogFireAndForget(ShowErrorAsync("トラックファイルが見つかりません", track.AssetPath), "Show missing Track Asset dialog", TrackContext(track, work));
            return;
        }

        _nowPlayingTrack = track;
        _NowPlayingWork = work;
        RecordPlaybackStart(work, track);
        PlayerElement.MediaPlayer.Source = MediaSource.CreateFromUri(new Uri(track.AssetPath));
        if (track.PlaybackPositionSeconds > 0 && (track.DurationSeconds == 0 || track.PlaybackPositionSeconds < track.DurationSeconds - 5))
        {
            PlayerElement.MediaPlayer.PlaybackSession.Position = TimeSpan.FromSeconds(track.PlaybackPositionSeconds);
        }

        PlayerElement.MediaPlayer.Play();

        NowPlayingTitleText.Text = $"{track.DiscTrackNumberText}. {track.Title}";
        NowPlayingWorkText.Text = work is null
            ? "ローカルライブラリ"
            : $"{work.WorkTitle} · {work.CreatorLine}";
        SetNowPlayingCoverImageSource(work?.CoverAssetPath);
        UpdateNowPlayingSourceLink(work);
        UpdatePlaybackUi();
        SetStatus("再生中");
        AppLog.Info("Playback started", TrackContext(track, work, new Dictionary<string, object?>
        {
            ["playQueueIndex"] = _playQueueIndex,
            ["playQueueCount"] = _playQueue.Count
        }));
        LogFireAndForget(SaveLibraryStateAsync(refreshLibraryView: true), "Save library state after playback start", TrackContext(track, work));
    }

    private void PlayPauseButton_Click(object sender, RoutedEventArgs e)
    {
        var player = PlayerElement.MediaPlayer;
        if (player.Source is null)
        {
            if (_SelectedWork is { Tracks.Count: > 0 } work)
            {
                PlayQueue(work.Tracks.ToList(), 0);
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

    private void VolumeFlyout_Opened(object sender, object e)
    {
        UpdateVolumeUi();
    }

    private void VolumeMuteButton_Click(object sender, RoutedEventArgs e)
    {
        var player = PlayerElement.MediaPlayer;
        player.IsMuted = !player.IsMuted;
        SavePlaybackVolumeSettings(player);
        UpdateVolumeUi();
    }

    private void VolumeSlider_ValueChanged(object sender, RangeBaseValueChangedEventArgs e)
    {
        if (_isUpdatingVolumeUi || PlayerElement?.MediaPlayer is not { } player)
        {
            return;
        }

        var volume = Math.Clamp(e.NewValue, VolumeSlider.Minimum, VolumeSlider.Maximum);
        player.Volume = volume / 100;
        player.IsMuted = volume <= 0;
        SavePlaybackVolumeSettings(player);
        UpdateVolumeUi();
    }

    private static int LoadPlaybackVolumePercent()
    {
        try
        {
            var settings = ApplicationData.Current.LocalSettings.Values;
            if (!settings.TryGetValue(PlaybackVolumePercentSettingKey, out var value) || value is null)
            {
                return DefaultPlaybackVolumePercent;
            }

            if (value is int percent)
            {
                return Math.Clamp(percent, 0, 100);
            }

            throw new InvalidOperationException(
                $"保存された音量設定の型が不正です: {value.GetType().FullName}");
        }
        catch (Exception ex)
        {
            AppLog.Warn("Playback volume setting load failed", ex, new Dictionary<string, object?>
            {
                ["settingKey"] = PlaybackVolumePercentSettingKey
            });
            return DefaultPlaybackVolumePercent;
        }
    }

    private static bool LoadPlaybackMuted()
    {
        try
        {
            var settings = ApplicationData.Current.LocalSettings.Values;
            if (!settings.TryGetValue(PlaybackMutedSettingKey, out var value) || value is null)
            {
                return false;
            }

            if (value is bool isMuted)
            {
                return isMuted;
            }

            throw new InvalidOperationException(
                $"保存されたミュート設定の型が不正です: {value.GetType().FullName}");
        }
        catch (Exception ex)
        {
            AppLog.Warn("Playback mute setting load failed", ex, new Dictionary<string, object?>
            {
                ["settingKey"] = PlaybackMutedSettingKey
            });
            return false;
        }
    }

    private static void SavePlaybackVolumeSettings(MediaPlayer player)
    {
        var volumePercent = Math.Clamp((int)Math.Round(player.Volume * 100), 0, 100);
        try
        {
            var settings = ApplicationData.Current.LocalSettings.Values;
            settings[PlaybackVolumePercentSettingKey] = volumePercent;
            settings[PlaybackMutedSettingKey] = player.IsMuted;
        }
        catch (Exception ex)
        {
            AppLog.Error("Playback volume settings save failed", ex, new Dictionary<string, object?>
            {
                ["settingKeys"] = $"{PlaybackVolumePercentSettingKey},{PlaybackMutedSettingKey}",
                ["volumePercent"] = volumePercent,
                ["isMuted"] = player.IsMuted
            });
        }
    }

    private void OpenNowPlayingWorkButton_Click(object sender, RoutedEventArgs e)
    {
        if (_NowPlayingWork is null)
        {
            return;
        }

        SelectWork(_NowPlayingWork);
        SetWorkPaneOpen(isOpen: true);
    }

    private async void NowPlayingSourceLinkButton_Click(object sender, RoutedEventArgs e)
    {
        await RunUiOperationAsync("Open now playing source link", async () =>
        {
            var uri = FindStoreWorkUri(_NowPlayingWork ?? _SelectedWork);
            if (uri is null)
            {
                return;
            }

            AppLog.Info("Opening source link", WorkContext(_NowPlayingWork ?? _SelectedWork, new Dictionary<string, object?>
            {
                ["uri"] = uri
            }));
            await Launcher.LaunchUriAsync(uri);
        }, WorkContext(_NowPlayingWork ?? _SelectedWork), showError: true);
    }

    private void UpdateNowPlayingSourceLink(LibraryWork? work)
    {
        NowPlayingSourceLinkButton.Visibility = FindStoreWorkUri(work) is null
            ? Visibility.Collapsed
            : Visibility.Visible;
    }

    private static Uri? FindStoreWorkUri(LibraryWork? work)
    {
        if (work is null)
        {
            return null;
        }

        foreach (var alias in work.SearchAliases)
        {
            if (!Uri.TryCreate(alias, UriKind.Absolute, out var uri))
            {
                continue;
            }

            var host = uri.Host.ToLowerInvariant();
            if (host.EndsWith("dlsite.com", StringComparison.OrdinalIgnoreCase) ||
                host.EndsWith("dmm.co.jp", StringComparison.OrdinalIgnoreCase) ||
                host.EndsWith("dmm.com", StringComparison.OrdinalIgnoreCase) ||
                host.EndsWith("fanza.jp", StringComparison.OrdinalIgnoreCase))
            {
                return uri;
            }
        }

        return null;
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
        PlayPauseButton.IsEnabled = hasSource || _SelectedWork is { Tracks.Count: > 0 };
        StopPlaybackButton.IsEnabled = hasSource || _playQueue.Count > 0;
        PreviousTrackButton.IsEnabled = _playQueueIndex > 0 || (_playQueueIndex == 0 && positionSeconds > 0);
        NextTrackButton.IsEnabled = _playQueueIndex >= 0 && _playQueueIndex + 1 < _playQueue.Count;
        OpenNowPlayingWorkButton.IsEnabled = _NowPlayingWork is not null;
        UpdateVolumeUi();
    }

    private void UpdateVolumeUi()
    {
        if (PlayerElement?.MediaPlayer is not { } player)
        {
            return;
        }

        var volumePercent = Math.Clamp((int)Math.Round(player.Volume * 100), 0, 100);
        var isSilent = player.IsMuted || volumePercent == 0;
        var glyph = isSilent ? "\uE74F" : "\uE767";

        _isUpdatingVolumeUi = true;
        try
        {
            VolumeSlider.Value = volumePercent;
            VolumeValueText.Text = volumePercent.ToString(CultureInfo.InvariantCulture);
            VolumeGlyph.Glyph = glyph;
            VolumeFlyoutGlyph.Glyph = glyph;
            ToolTipService.SetToolTip(
                VolumeButton,
                player.IsMuted ? $"音量: {volumePercent}%（ミュート）" : $"音量: {volumePercent}%");
        }
        finally
        {
            _isUpdatingVolumeUi = false;
        }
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
        try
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
            LogFireAndForget(SaveLibraryStateAsync(refreshLibraryView: false), "Save periodic playback position", TrackContext(_nowPlayingTrack, _NowPlayingWork));
        }
        catch (Exception ex)
        {
            AppLog.Error("Playback progress timer failed", ex, TrackContext(_nowPlayingTrack, _NowPlayingWork));
        }
    }

    private void SaveCurrentPlaybackPosition()
    {
        if (_nowPlayingTrack is null)
        {
            return;
        }

        var position = CurrentPlaybackPositionSeconds();
        _nowPlayingTrack.PlaybackPositionSeconds = position;
        if (_NowPlayingWork is not null)
        {
            _NowPlayingWork.LastPlayedTrackId = _nowPlayingTrack.Id;
            _NowPlayingWork.PlaybackPositionSeconds = position;
        }
    }

    private int CurrentPlaybackPositionSeconds()
    {
        return Math.Max(0, (int)Math.Round(PlayerElement.MediaPlayer.PlaybackSession.Position.TotalSeconds));
    }

    private void RecordPlaybackStart(LibraryWork? work, LibraryTrack track)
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

        if (work is null)
        {
            return;
        }

        work.PlayCount++;
        work.LastPlayedAt = now;
        work.LastPlayedTrackId = track.Id;
        work.PlaybackHistory.Insert(0, new LibraryPlaybackEvent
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
        if (_NowPlayingWork is not null)
        {
            _NowPlayingWork.PlaybackPositionSeconds = 0;
        }
    }

    private LibraryWork? FindWorkForTrack(LibraryTrack track)
    {
        return _works.FirstOrDefault(work => work.Tracks.Any(candidate => candidate.Id == track.Id));
    }

    private async Task SaveLibraryStateAsync(bool refreshLibraryView = false)
    {
        try
        {
            await _libraryStore.SaveAsync(_works);
            if (refreshLibraryView)
            {
                ApplyLibraryFilters(selectFirstIfNeeded: false);
            }
        }
        catch (Exception ex)
        {
            AppLog.Warn("Playback library state save failed", ex, TrackContext(_nowPlayingTrack, _NowPlayingWork));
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

    private async void AutoplaySettingsButton_Click(object sender, RoutedEventArgs e)
    {
        await RunUiOperationAsync("Autoplay settings dialog", ShowAutoplaySettingsDialogAsync, showError: true);
    }

    private async Task ShowAutoplaySettingsDialogAsync()
    {
        var content = new StackPanel { Spacing = 8 };
        content.Children.Add(new TextBlock
        {
            Text = "CD挿入時の動作をWindowsで変更します。",
            TextWrapping = TextWrapping.Wrap
        });

        var dialog = new ContentDialog
        {
            XamlRoot = XamlRoot,
            Title = "自動再生",
            Content = content,
            PrimaryButtonText = "設定を開く",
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
        catch (Exception ex)
        {
            AppLog.Warn("Windows autoplay settings launch failed", ex);
            // Fall through to the manual navigation guidance below.
        }

        await ShowErrorAsync(
            "Windowsの設定を開けませんでした",
            "設定アプリから「Bluetooth とデバイス」→「自動再生」を開いて確認してください。");
    }

    private void UpdateLibrarySummary()
    {
        var trackCount = _works.Sum(work => work.Tracks.Count);
        LibrarySummaryText.Text = $"{_works.Count} ワーク · {trackCount} トラック";
    }

    private void SetStatus(string text)
    {
        // Operation progress is shown in the dialog or panel that owns the operation.
    }

    private async Task<AppDialogResult> ShowSyncPlanDialogAsync(CloudSyncPlan plan)
    {
        var availableHeight = ActualHeight > 0 ? ActualHeight : 720;
        var dialogHeight = Math.Min(Math.Max(availableHeight - 180, 420), 620);

        var content = new Grid
        {
            Height = dialogHeight - 132,
            RowSpacing = 12
        };
        content.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        content.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });

        var summary = new StackPanel { Spacing = 4 };
        summary.Children.Add(new TextBlock
        {
            Text = plan.HasSkippedWorks
                ? $"{plan.TotalItems} 件を同期し、{plan.BlockedWorks.Count} 件をスキップします"
                : plan.TotalItems == 0 ? "同期対象はありません" : $"{plan.TotalItems} 件を同期します",
            FontSize = 18,
            FontWeight = Microsoft.UI.Text.FontWeights.SemiBold
        });
        summary.Children.Add(new TextBlock
        {
            Text = $"送信 {plan.Works.Count} 件 / クラウド削除 {plan.DeletedWorks.Count} 件 / 要確認 {plan.BlockedWorks.Count} 件",
            Foreground = (Brush)Application.Current.Resources["TextFillColorSecondaryBrush"]
        });
        summary.Children.Add(new TextBlock
        {
            Text = plan.HasSkippedWorks
                ? "スキップ対象はWorkerへ送信しません。同期可能なワーク、削除記録、Drive整理だけを実行します。"
                : "送信はWorkerへワーク情報を反映し、未アップロードの音声・カバーだけGoogle Driveへアップロードします。クラウド削除は、このPCに残っている削除記録をWorkerへ通知します。",
            FontSize = 12,
            Foreground = (Brush)Application.Current.Resources["TextFillColorTertiaryBrush"],
            TextWrapping = TextWrapping.WrapWholeWords
        });
        content.Children.Add(summary);

        var itemList = new ListView
        {
            Header = "同期対象",
            ItemsSource = CreateSyncPlanRows(plan),
            ItemTemplate = CreateSyncPlanRowTemplate(),
            SelectionMode = ListViewSelectionMode.None
        };
        Grid.SetRow(itemList, 1);
        content.Children.Add(itemList);

        return await ShowAppDialogAsync(
            "同期内容の確認",
            content,
            plan.TotalItems == 0 ? "" : "同期開始",
            "",
            plan.TotalItems == 0 ? "閉じる" : "キャンセル",
            760);
    }

    private async Task ShowSyncProgressDialogAsync()
    {
        if (AppDialogOverlay.Visibility == Visibility.Visible)
        {
            return;
        }

        var plan = _activeSyncPlan;
        if (plan is null)
        {
            await ShowMessageAsync("同期の進捗", "現在実行中の同期はありません。");
            return;
        }

        var content = new Grid
        {
            MaxHeight = 520,
            RowSpacing = 12
        };
        content.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        content.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        content.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        content.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });

        var summary = new StackPanel { Spacing = 4 };
        _syncProgressDialogSummaryText = new TextBlock
        {
            FontSize = 18,
            FontWeight = Microsoft.UI.Text.FontWeights.SemiBold
        };
        _syncProgressDialogCurrentText = new TextBlock
        {
            Foreground = (Brush)Application.Current.Resources["TextFillColorSecondaryBrush"],
            TextTrimming = TextTrimming.CharacterEllipsis
        };
        _syncProgressDialogDetailText = new TextBlock
        {
            FontSize = 12,
            Foreground = (Brush)Application.Current.Resources["TextFillColorTertiaryBrush"],
            TextWrapping = TextWrapping.WrapWholeWords
        };
        summary.Children.Add(_syncProgressDialogSummaryText);
        summary.Children.Add(_syncProgressDialogCurrentText);
        summary.Children.Add(_syncProgressDialogDetailText);
        content.Children.Add(summary);

        _syncProgressDialogProgressBar = new ProgressBar
        {
            Minimum = 0,
            Maximum = Math.Max(1, plan.TotalItems),
            Height = 6
        };
        Grid.SetRow(_syncProgressDialogProgressBar, 1);
        content.Children.Add(_syncProgressDialogProgressBar);

        var targetSummary = new TextBlock
        {
            Text = $"送信 {plan.Works.Count} 件 / クラウド削除 {plan.DeletedWorks.Count} 件",
            FontSize = 12,
            Foreground = (Brush)Application.Current.Resources["TextFillColorSecondaryBrush"]
        };
        Grid.SetRow(targetSummary, 2);
        content.Children.Add(targetSummary);

        _syncProgressRows.Clear();
        foreach (var row in CreateSyncProgressRows(plan))
        {
            _syncProgressRows.Add(row);
        }

        var itemList = new ListView
        {
            Header = "同期対象",
            ItemsSource = _syncProgressRows,
            ItemTemplate = CreateSyncProgressRowTemplate(),
            SelectionMode = ListViewSelectionMode.None,
            MaxHeight = 300
        };
        Grid.SetRow(itemList, 3);
        content.Children.Add(itemList);

        try
        {
            UpdateSyncProgressDialogContent();
            var result = await ShowAppDialogAsync("同期の進捗", content, "", _isSyncing ? "中断" : "", "閉じる", 760);
            if (_isSyncing && result == AppDialogResult.Secondary)
            {
                _activeSyncCancellation?.Cancel();
                SetStatus("同期を中断しています");
            }
        }
        finally
        {
            _syncProgressDialogSummaryText = null;
            _syncProgressDialogCurrentText = null;
            _syncProgressDialogDetailText = null;
            _syncProgressDialogProgressBar = null;
        }
    }

    private void UpdateSyncProgress(CloudSyncProgress progress)
    {
        _activeSyncProgress = progress;
        SetStatus(progress.Detail);
        UpdateSyncProgressDialogContent();
    }

    private void UpdateSyncProgressDialogContent()
    {
        if (_activeSyncProgress is not { } progress)
        {
            return;
        }

        var displayNumber = progress.CompletedItems >= progress.TotalItems
            ? progress.TotalItems
            : progress.CurrentItemNumber;
        displayNumber = Math.Clamp(displayNumber, 0, progress.TotalItems);

        if (_syncProgressDialogSummaryText is not null)
        {
            _syncProgressDialogSummaryText.Text = $"進捗 {displayNumber}/{progress.TotalItems}";
        }

        if (_syncProgressDialogCurrentText is not null)
        {
            _syncProgressDialogCurrentText.Text = string.IsNullOrWhiteSpace(progress.CurrentTitle)
                ? progress.Operation
                : $"{progress.Operation}: {progress.CurrentTitle}";
        }

        if (_syncProgressDialogDetailText is not null)
        {
            _syncProgressDialogDetailText.Text = progress.Detail;
        }

        if (_syncProgressDialogProgressBar is not null)
        {
            _syncProgressDialogProgressBar.Value = Math.Clamp(progress.CompletedItems, 0, progress.TotalItems);
        }

        UpdateSyncProgressRows(progress);
    }

    private void HideSyncProgressDialog()
    {
        if (AppDialogOverlay.Visibility == Visibility.Visible)
        {
            CompleteAppDialog(AppDialogResult.Close);
        }
    }

    private void InitializeStoreImportProgress(StoreProviderOption provider, int totalSteps, bool refreshCandidates, bool downloadAudio)
    {
        _storeImportProgressRows.Clear();
        foreach (var row in CreateStoreImportProgressRows(refreshCandidates, downloadAudio))
        {
            _storeImportProgressRows.Add(row);
        }

        UpdateStoreImportProgress(new StoreImportProgress(1, 0, totalSteps, "準備", provider.Label, $"{provider.Label}連携を開始しています")
        {
            BadgeText = "..."
        });
    }

    private void UpdateStoreImportProgress(StoreImportProgress progress)
    {
        _activeStoreImportProgress = progress;
        SetStatus(progress.Detail);
        UpdateStoreImportProgressDialogContent();
    }

    private void QueueStoreBrowserProgress(StoreBrowserProgressEvent progress)
    {
        if (DispatcherQueue.HasThreadAccess)
        {
            HandleStoreBrowserProgress(progress);
            return;
        }

        DispatcherQueue.TryEnqueue(() => HandleStoreBrowserProgress(progress));
    }

    private void HandleStoreBrowserProgress(StoreBrowserProgressEvent progress)
    {
        if (!string.Equals(progress.Phase, "download", StringComparison.OrdinalIgnoreCase))
        {
            return;
        }

        var baseProgress = _activeStoreImportProgress;
        if (baseProgress is null)
        {
            return;
        }

        var status = progress.Status switch
        {
            "saving" => "保存中",
            "downloaded" => "ダウンロード完了",
            "skipped" when progress.Reason == "split_download_page" => "分割ダウンロードをスキップ",
            "skipped" => "スキップ",
            "failed" => "ダウンロード失敗",
            _ => "ダウンロード中"
        };
        var detail = progress.Total > 0
            ? $"{progress.Current}/{progress.Total} 件目: {status}"
            : status;
        UpdateStoreImportProgress(baseProgress with
        {
            CurrentTitle = progress.ExternalWorkId,
            Detail = detail,
            BadgeText = progress.Total > 0
                ? $"{Math.Clamp(progress.Current, 0, progress.Total)}/{progress.Total}"
                : baseProgress.BadgeText
        });
    }

    private async Task ShowStoreImportProgressDialogAsync()
    {
        if (AppDialogOverlay.Visibility == Visibility.Visible)
        {
            return;
        }

        if (_activeStoreImportProgress is null)
        {
            await ShowMessageAsync("DMM/DLsite連携の進捗", "現在実行中のDMM/DLsite連携はありません。");
            return;
        }

        var content = new Grid
        {
            MaxHeight = 520,
            RowSpacing = 12
        };
        content.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        content.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        content.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });

        var summary = new StackPanel { Spacing = 4 };
        _storeImportProgressDialogSummaryText = new TextBlock
        {
            FontSize = 18,
            FontWeight = Microsoft.UI.Text.FontWeights.SemiBold
        };
        _storeImportProgressDialogCurrentText = new TextBlock
        {
            Foreground = (Brush)Application.Current.Resources["TextFillColorSecondaryBrush"],
            TextTrimming = TextTrimming.CharacterEllipsis
        };
        _storeImportProgressDialogDetailText = new TextBlock
        {
            FontSize = 12,
            Foreground = (Brush)Application.Current.Resources["TextFillColorTertiaryBrush"],
            TextWrapping = TextWrapping.WrapWholeWords
        };
        summary.Children.Add(_storeImportProgressDialogSummaryText);
        summary.Children.Add(_storeImportProgressDialogCurrentText);
        summary.Children.Add(_storeImportProgressDialogDetailText);
        content.Children.Add(summary);

        _storeImportProgressDialogProgressBar = new ProgressBar
        {
            Minimum = 0,
            Maximum = Math.Max(1, _activeStoreImportProgress.TotalItems),
            Height = 6
        };
        Grid.SetRow(_storeImportProgressDialogProgressBar, 1);
        content.Children.Add(_storeImportProgressDialogProgressBar);

        var itemList = new ListView
        {
            Header = "処理",
            ItemsSource = _storeImportProgressRows,
            ItemTemplate = CreateSyncProgressRowTemplate(),
            SelectionMode = ListViewSelectionMode.None,
            MaxHeight = 340
        };
        Grid.SetRow(itemList, 2);
        content.Children.Add(itemList);

        try
        {
            UpdateStoreImportProgressDialogContent();
            await ShowAppDialogAsync("DMM/DLsite連携の進捗", content, "", "", "閉じる", 760);
        }
        finally
        {
            _storeImportProgressDialogSummaryText = null;
            _storeImportProgressDialogCurrentText = null;
            _storeImportProgressDialogDetailText = null;
            _storeImportProgressDialogProgressBar = null;
        }
    }

    private void UpdateStoreImportProgressDialogContent()
    {
        if (_activeStoreImportProgress is not { } progress)
        {
            return;
        }

        var displayNumber = progress.CompletedItems >= progress.TotalItems
            ? progress.TotalItems
            : progress.CurrentItemNumber;
        displayNumber = Math.Clamp(displayNumber, 0, progress.TotalItems);

        if (_storeImportProgressDialogSummaryText is not null)
        {
            _storeImportProgressDialogSummaryText.Text = $"進捗 {GetStoreImportPhaseShortLabel(progress.Operation)} {progress.BadgeText ?? $"{displayNumber}/{progress.TotalItems}"}";
        }

        if (_storeImportProgressDialogCurrentText is not null)
        {
            _storeImportProgressDialogCurrentText.Text = string.IsNullOrWhiteSpace(progress.CurrentTitle)
                ? progress.Operation
                : $"{progress.Operation}: {progress.CurrentTitle}";
        }

        if (_storeImportProgressDialogDetailText is not null)
        {
            _storeImportProgressDialogDetailText.Text = progress.Detail;
        }

        if (_storeImportProgressDialogProgressBar is not null)
        {
            _storeImportProgressDialogProgressBar.Value = Math.Clamp(progress.CompletedItems, 0, progress.TotalItems);
        }

        UpdateStoreImportProgressRows(progress);
    }

    private static string GetStoreImportPhaseShortLabel(string operation)
    {
        return operation switch
        {
            "候補更新" => "Up",
            "ダウンロード" => "DL",
            "取り込み" => "In",
            "カバー" => "Img",
            "Track紐づけ" => "Track",
            "完了" => "OK",
            _ => "..."
        };
    }

    private async Task ShowGoogleDriveAccountDialogAsync()
    {
        var syncSettingsError = await TryGetSyncSettingsErrorAsync();
        var account = syncSettingsError is null
            ? await TryLoadGoogleDriveAccountInfoAsync()
            : null;
        var content = new StackPanel { Spacing = 8 };
        content.Children.Add(new TextBlock
        {
            Text = account is null
                ? "Googleアカウント: 未接続または未確認"
                : $"Googleアカウント: {account.Label}",
            FontSize = 16,
            FontWeight = Microsoft.UI.Text.FontWeights.SemiBold,
            TextWrapping = TextWrapping.WrapWholeWords
        });
        content.Children.Add(new TextBlock
        {
            Text = "同期時の音声・カバーアップロードに使うGoogleアカウントです。変更すると保存済みログインを解除し、新しいアカウントへアセットをアップロードし直します。",
            Foreground = (Brush)Application.Current.Resources["TextFillColorSecondaryBrush"],
            TextWrapping = TextWrapping.WrapWholeWords
        });
        if (syncSettingsError is not null)
        {
            content.Children.Add(new TextBlock
            {
                Text = syncSettingsError,
                Foreground = (Brush)Application.Current.Resources["SystemFillColorCriticalBrush"],
                TextWrapping = TextWrapping.WrapWholeWords
            });
            content.Children.Add(new TextBlock
            {
                Text = "Google Drive同期を使うには sync-settings.json にOAuthクライアント設定が必要です。",
                Foreground = (Brush)Application.Current.Resources["TextFillColorSecondaryBrush"],
                TextWrapping = TextWrapping.WrapWholeWords
            });
        }

        var result = await ShowAppDialogAsync(
            "Googleアカウント",
            content,
            syncSettingsError is null ? "アカウント変更" : "設定フォルダを開く",
            "",
            "閉じる",
            560);
        if (result == AppDialogResult.Primary)
        {
            if (syncSettingsError is null)
            {
                await ChangeGoogleDriveAccountAsync();
            }
            else
            {
                OpenSyncSettingsFolder();
            }
        }
    }

    private static async Task<string?> TryGetSyncSettingsErrorAsync()
    {
        try
        {
            await DesktopSyncOptions.LoadAsync();
            return null;
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or JsonException or InvalidOperationException)
        {
            AppLog.Warn("Sync settings validation failed", ex, new Dictionary<string, object?>
            {
                ["settingsPath"] = DesktopSyncOptions.SettingsPath
            });
            return ex.Message;
        }
    }

    private async Task<GoogleDriveAccountInfo?> TryLoadGoogleDriveAccountInfoAsync()
    {
        if (!GoogleDriveAssetStore.HasSavedAccount())
        {
            return null;
        }

        try
        {
            var options = await DesktopSyncOptions.LoadAsync();
            return await new GoogleDriveAssetStore(options).GetAccountInfoAsync();
        }
        catch (Exception ex)
        {
            AppLog.Warn("Google Drive account info load failed", ex);
            return null;
        }
    }

    private async Task ChangeGoogleDriveAccountAsync()
    {
        var confirmContent = new TextBlock
        {
            Text = "保存済みのGoogleログインを解除して、次に選んだアカウントへアセットをアップロードし直します。既存のローカルワークは削除しません。",
            TextWrapping = TextWrapping.WrapWholeWords
        };
        if (await ShowAppDialogAsync("Googleアカウントを変更", confirmContent, "変更する", "", "キャンセル", 560) != AppDialogResult.Primary)
        {
            return;
        }

        await Task.Yield();

        try
        {
            SetStatus("Googleアカウントを変更しています");
            var options = await DesktopSyncOptions.LoadAsync();
            using var accountBackup = GoogleDriveAssetStore.BackupSavedAccount();
            GoogleDriveAssetStore.ClearSavedAccount();

            SetStatus("Googleログインをブラウザで開いています");
            var account = await new GoogleDriveAssetStore(options).SelectAccountAsync();

            SetStatus("Google Driveの同期履歴をリセットしています");
            CloudSyncService.ClearSyncState();
            ClearGoogleDriveFileIds();
            await _libraryStore.SaveAsync(_works);
            accountBackup.Commit();

            await ShowAppDialogAsync(
                "Googleアカウントを変更しました",
                new TextBlock
                {
                    Text = $"現在のGoogleアカウント: {account.Label}",
                    TextWrapping = TextWrapping.WrapWholeWords
                },
                "",
                "",
                "閉じる",
                560);
            SetStatus("Googleアカウントを変更しました");
        }
        catch (Exception ex)
        {
            AppLog.Error("Google Drive account change failed", ex);
            SetStatus("Googleアカウントの変更に失敗しました");
            await ShowAppDialogAsync(
                "Googleアカウントを変更できませんでした",
                new TextBlock
                {
                    Text = ex.Message,
                    TextWrapping = TextWrapping.WrapWholeWords
                },
                "",
                "",
                "閉じる",
                560);
        }
    }

    private static void OpenSyncSettingsFolder()
    {
        var directoryPath = Path.GetDirectoryName(DesktopSyncOptions.SettingsPath)
            ?? Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
        Directory.CreateDirectory(directoryPath);
        using var _ = Process.Start(new ProcessStartInfo
        {
            FileName = directoryPath,
            UseShellExecute = true
        });
    }

    private void ClearGoogleDriveFileIds()
    {
        foreach (var asset in _works.SelectMany(work => work.Assets))
        {
            asset.DriveFileId = "";
        }
    }

    private Task<AppDialogResult> ShowAppDialogAsync(
        string title,
        UIElement content,
        string primaryButtonText,
        string secondaryButtonText,
        string closeButtonText,
        double width)
    {
        _appDialogCompletion = new TaskCompletionSource<AppDialogResult>();
        AppDialogHost.Width = Math.Min(width, Math.Max(360, ActualWidth - 48));
        AppDialogTitleText.Text = title;
        AppDialogContentPresenter.Content = content;
        ConfigureAppDialogButton(AppDialogPrimaryButton, primaryButtonText);
        ConfigureAppDialogButton(AppDialogSecondaryButton, secondaryButtonText);
        ConfigureAppDialogButton(AppDialogCloseButton, closeButtonText);
        AppDialogOverlay.Visibility = Visibility.Visible;
        return _appDialogCompletion.Task;
    }

    private static void ConfigureAppDialogButton(Button button, string text)
    {
        button.Content = text;
        button.Visibility = string.IsNullOrWhiteSpace(text) ? Visibility.Collapsed : Visibility.Visible;
    }

    private void AppDialogPrimaryButton_Click(object sender, RoutedEventArgs e)
    {
        CompleteAppDialog(AppDialogResult.Primary);
    }

    private void AppDialogSecondaryButton_Click(object sender, RoutedEventArgs e)
    {
        CompleteAppDialog(AppDialogResult.Secondary);
    }

    private void AppDialogCloseButton_Click(object sender, RoutedEventArgs e)
    {
        CompleteAppDialog(AppDialogResult.Close);
    }

    private void CompleteAppDialog(AppDialogResult result)
    {
        var completion = _appDialogCompletion;
        _appDialogCompletion = null;
        AppDialogOverlay.Visibility = Visibility.Collapsed;
        AppDialogContentPresenter.Content = null;
        completion?.TrySetResult(result);
    }

    private void SetNowPlayingCoverImageSource(string? path, bool force = false)
    {
        var normalizedPath = NormalizeExistingPath(path);
        if (!force && string.Equals(_nowPlayingCoverPath, normalizedPath, StringComparison.OrdinalIgnoreCase))
        {
            return;
        }

        _nowPlayingCoverPath = normalizedPath;
        NowPlayingCoverImage.Source = normalizedPath is null
            ? null
            : CreateBitmapImage(normalizedPath);
    }

    private BitmapImage? CreateBitmapImage(string? path)
    {
        var fullPath = NormalizeExistingPath(path);
        if (fullPath is null)
        {
            return null;
        }

        if (_coverImageCache.TryGetValue(fullPath, out var image))
        {
            return image;
        }

        image = new BitmapImage(new Uri(fullPath));
        _coverImageCache[fullPath] = image;
        return image;
    }

    private void ClearCachedCoverImage(string? path)
    {
        if (string.IsNullOrWhiteSpace(path))
        {
            return;
        }

        _coverImageCache.Remove(Path.GetFullPath(path));
    }

    private static string? NormalizeExistingPath(string? path)
    {
        return string.IsNullOrWhiteSpace(path) || !File.Exists(path)
            ? null
            : Path.GetFullPath(path);
    }

    private async Task ShowMessageAsync(string title, string message)
    {
        var dialog = new ContentDialog
        {
            XamlRoot = XamlRoot,
            Title = title,
            Content = message,
            CloseButtonText = "閉じる"
        };

        await dialog.ShowAsync();
    }

    private async Task ShowErrorAsync(string title, string message)
    {
        await ShowMessageAsync(title, message);
    }

    private async Task ShowCdNotFoundDialogAsync()
    {
        var dialog = new ContentDialog
        {
            XamlRoot = XamlRoot,
            Title = "CDが見つかりません",
            Content = "CDを挿入するか、ファイルから登録します。",
            PrimaryButtonText = "ファイルを取り込む",
            CloseButtonText = "閉じる",
            DefaultButton = ContentDialogButton.Primary
        };

        var result = await dialog.ShowAsync();
        if (result == ContentDialogResult.Primary)
        {
            await ImportLocalFilesAsync();
        }
    }

    private void RefreshRecentWorkBindings()
    {
        var selected = RecentWorksView.SelectedItem;
        RecentWorksView.ItemsSource = null;
        RecentWorksView.ItemsSource = _visibleWorks;
        RecentWorksView.SelectedItem = selected;
    }

    private static IEnumerable<LibraryCreator> ReadCreatorRows(IEnumerable<CreatorEditorRow> rows)
    {
        return rows
            .Select(row =>
            {
                var name = row.NameBox.Text.Trim();
                if (string.IsNullOrWhiteSpace(name))
                {
                    return null;
                }

                return new LibraryCreator
                {
                    Name = name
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
                Name = creator.Name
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

    private static string FormatEditableTags(IEnumerable<string> tags)
    {
        return string.Join(", ", tags.Select(LibraryWork.FormatDisplayTag));
    }

    private static IReadOnlyList<string> ParseEditableTags(string value)
    {
        return ParseTags(value)
            .Select(NormalizeEditableTag)
            .Distinct(StringComparer.CurrentCultureIgnoreCase)
            .OrderBy(tag => tag, StringComparer.CurrentCultureIgnoreCase)
            .ToList();
    }

    private static string NormalizeEditableTag(string tag)
    {
        return tag.Trim().ToLowerInvariant() switch
        {
            "j-pop" => "j-pop",
            "バンド" or "band" => "band",
            "ロック" or "rock" => "rock",
            "アニメ" or "anime" => "anime",
            "cd取り込み" or "cd-import" => "cd-import",
            "音楽" or "music" or "song" => "music",
            "朗読" or "spoken-word" or "spoken_word" => "spoken-word",
            "ドラマ" or "drama" or "drama-cd" or "drama_cd" => "drama",
            "asmr" => "asmr",
            "オーディオブック" or "audiobook" => "audiobook",
            "効果音" or "sound-effect" or "sound_effect" => "sound-effect",
            "ローカルファイル" or "local-file" or "local_files" => "local-file",
            _ => tag.Trim()
        };
    }

    private static string InferWorkKind(DiscMetadata? metadata)
    {
        var haystack = $"{metadata?.WorkTitle} {metadata?.WorkTitle} {metadata?.Genre}".ToLowerInvariant();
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

    private static List<MetadataOption> CreateMetadataOptions(IReadOnlyList<DiscMetadataCandidate> candidates)
    {
        var orderedCandidates = candidates
            .OrderByDescending(candidate => candidate.IsDefault)
            .ThenByDescending(candidate => candidate.Score)
            .ThenBy(candidate => candidate.Metadata.WorkTitle, StringComparer.CurrentCultureIgnoreCase)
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
                metadataTrack?.Title ?? $"トラック {trackNumber:00}",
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

    private static DataTemplate CreateLocalImportTrackTemplate()
    {
        const string xaml = """
            <DataTemplate xmlns="http://schemas.microsoft.com/winfx/2006/xaml/presentation">
                <Grid Height="44" ColumnSpacing="12">
                    <Grid.ColumnDefinitions>
                        <ColumnDefinition Width="40" />
                        <ColumnDefinition Width="*" />
                        <ColumnDefinition Width="150" />
                    </Grid.ColumnDefinitions>
                    <TextBlock
                        Grid.Column="0"
                        VerticalAlignment="Center"
                        FontSize="12"
                        Foreground="{ThemeResource TextFillColorSecondaryBrush}"
                        Text="{Binding NumberText}" />
                    <TextBlock
                        Grid.Column="1"
                        VerticalAlignment="Center"
                        FontSize="13"
                        Text="{Binding SourceTitle}"
                        TextTrimming="CharacterEllipsis" />
                    <TextBlock
                        Grid.Column="2"
                        VerticalAlignment="Center"
                        FontSize="12"
                        Foreground="{ThemeResource TextFillColorTertiaryBrush}"
                        Text="{Binding ImportTitle}"
                        TextTrimming="CharacterEllipsis" />
                </Grid>
            </DataTemplate>
            """;
        return (DataTemplate)XamlReader.Load(xaml);
    }

    private static IReadOnlyList<SyncPlanRow> CreateSyncPlanRows(CloudSyncPlan plan)
    {
        var rows = new List<SyncPlanRow>();
        rows.AddRange(plan.BlockedWorks.Select(item => new SyncPlanRow(
            "スキップ",
            item.Work.WorkTitle,
            $"{item.Reason} / {item.WorkId}")));
        rows.AddRange(plan.Works.Select(item => new SyncPlanRow(
            item.ActionLabel,
            item.Work.WorkTitle,
            $"{item.Reason} / {item.Work.TrackCount} トラック · {item.Work.CreatorLine}")));
        rows.AddRange(plan.DeletedWorks.Select(item => new SyncPlanRow(
            "クラウド削除",
            item.WorkId,
            "このPCで削除済みとして残っているワークIDをWorkerへ通知します。ローカルの現在のライブラリからは削除済みです。")));
        if (plan.CleanupLegacyDriveLayout)
        {
            rows.Add(new SyncPlanRow(
                "Drive整理",
                "旧Drive配置",
                "Audixa/v1 以外の旧フォルダや平文ファイルをGoogle Driveのゴミ箱へ移動します。"));
        }
        return rows;
    }

    private static DataTemplate CreateSyncPlanRowTemplate()
    {
        const string xaml = """
            <DataTemplate xmlns="http://schemas.microsoft.com/winfx/2006/xaml/presentation">
                <Grid MinHeight="44" Padding="0,5" ColumnSpacing="12">
                    <Grid.ColumnDefinitions>
                        <ColumnDefinition Width="82" />
                        <ColumnDefinition Width="*" />
                    </Grid.ColumnDefinitions>
                    <Border
                        Padding="8,2"
                        VerticalAlignment="Center"
                        Background="{ThemeResource LayerFillColorDefaultBrush}"
                        BorderBrush="{ThemeResource CardStrokeColorDefaultBrush}"
                        BorderThickness="1"
                        CornerRadius="4">
                        <TextBlock
                            HorizontalAlignment="Center"
                            FontSize="11"
                            Text="{Binding Operation}" />
                    </Border>
                    <StackPanel Grid.Column="1" VerticalAlignment="Center" Spacing="2">
                        <TextBlock
                            FontSize="13"
                            FontWeight="SemiBold"
                            Text="{Binding Title}"
                            TextTrimming="CharacterEllipsis" />
                        <TextBlock
                            FontSize="12"
                            Foreground="{ThemeResource TextFillColorSecondaryBrush}"
                            Text="{Binding Detail}"
                            TextTrimming="CharacterEllipsis" />
                    </StackPanel>
                </Grid>
            </DataTemplate>
            """;
        return (DataTemplate)XamlReader.Load(xaml);
    }

    private static IReadOnlyList<SyncProgressRow> CreateSyncProgressRows(CloudSyncPlan plan)
    {
        var rows = new List<SyncProgressRow>();
        rows.AddRange(plan.Works.Select(item => new SyncProgressRow(
            item.ActionLabel,
            item.Work.WorkTitle,
            $"{item.Reason} / {item.Work.TrackCount} トラック · {item.Work.CreatorLine}")));
        rows.AddRange(plan.DeletedWorks.Select(item => new SyncProgressRow(
            "クラウド削除",
            item.WorkId,
            "このPCで削除済みとして残っているワークIDをWorkerへ通知します。ローカルの現在のライブラリからは削除済みです。")));
        if (plan.CleanupLegacyDriveLayout)
        {
            rows.Add(new SyncProgressRow(
                "Drive整理",
                "旧Drive配置",
                "Audixa/v1 以外の旧フォルダや平文ファイルをGoogle Driveのゴミ箱へ移動します。"));
        }
        return rows;
    }

    private static IReadOnlyList<SyncProgressRow> CreateStoreImportProgressRows(bool refreshCandidates, bool downloadAudio)
    {
        var rows = new List<SyncProgressRow>();
        if (refreshCandidates)
        {
            rows.Add(new SyncProgressRow("候補更新", "ストア購入履歴", "音声候補を更新します"));
        }

        if (downloadAudio)
        {
            rows.Add(new SyncProgressRow("ダウンロード", "未取得ファイル", "未取得の音声ファイルをダウンロードします"));
        }

        rows.Add(new SyncProgressRow("取り込み", "Work作成", "候補をライブラリのWorkに変換します"));
        rows.Add(new SyncProgressRow("カバー", "画像保存", "ストアのカバー画像をローカルAssetに保存します"));
        rows.Add(new SyncProgressRow("Track紐づけ", "音声ファイル", "ダウンロード済み音声をTrackとして追加します"));
        return rows;
    }

    private static DataTemplate CreateSyncProgressRowTemplate()
    {
        const string xaml = """
            <DataTemplate xmlns="http://schemas.microsoft.com/winfx/2006/xaml/presentation">
                <Grid MinHeight="44" Padding="0,5" ColumnSpacing="10">
                    <Grid.ColumnDefinitions>
                        <ColumnDefinition Width="26" />
                        <ColumnDefinition Width="82" />
                        <ColumnDefinition Width="*" />
                    </Grid.ColumnDefinitions>
                    <TextBlock
                        Grid.Column="0"
                        HorizontalAlignment="Center"
                        VerticalAlignment="Center"
                        FontSize="16"
                        FontWeight="SemiBold"
                        Foreground="{ThemeResource AccentTextFillColorPrimaryBrush}"
                        Text="{Binding StateGlyph}" />
                    <Border
                        Grid.Column="1"
                        Padding="8,2"
                        VerticalAlignment="Center"
                        Background="{ThemeResource LayerFillColorDefaultBrush}"
                        BorderBrush="{ThemeResource CardStrokeColorDefaultBrush}"
                        BorderThickness="1"
                        CornerRadius="4">
                        <TextBlock
                            HorizontalAlignment="Center"
                            FontSize="11"
                            Text="{Binding Operation}" />
                    </Border>
                    <StackPanel Grid.Column="2" VerticalAlignment="Center" Spacing="2">
                        <Grid ColumnSpacing="8">
                            <Grid.ColumnDefinitions>
                                <ColumnDefinition Width="*" />
                                <ColumnDefinition Width="Auto" />
                            </Grid.ColumnDefinitions>
                            <TextBlock
                                FontSize="13"
                                FontWeight="SemiBold"
                                Text="{Binding Title}"
                                TextTrimming="CharacterEllipsis" />
                            <TextBlock
                                Grid.Column="1"
                                FontSize="11"
                                Foreground="{ThemeResource TextFillColorSecondaryBrush}"
                                Text="{Binding StateText}" />
                        </Grid>
                        <TextBlock
                            FontSize="12"
                            Foreground="{ThemeResource TextFillColorSecondaryBrush}"
                            Text="{Binding Detail}"
                            TextTrimming="CharacterEllipsis" />
                    </StackPanel>
                </Grid>
            </DataTemplate>
            """;
        return (DataTemplate)XamlReader.Load(xaml);
    }

    private void UpdateSyncProgressRows(CloudSyncProgress progress)
    {
        if (_syncProgressRows.Count == 0 || progress.TotalItems == 0)
        {
            return;
        }

        var completedItems = Math.Clamp(progress.CompletedItems, 0, _syncProgressRows.Count);
        var currentIndex = progress.CompletedItems < progress.TotalItems
            ? Math.Clamp(progress.CurrentItemNumber - 1, 0, _syncProgressRows.Count - 1)
            : -1;

        for (var index = 0; index < _syncProgressRows.Count; index++)
        {
            if (index < completedItems)
            {
                _syncProgressRows[index].SetState("完了", "✓");
            }
            else if (index == currentIndex)
            {
                _syncProgressRows[index].SetState("同期中", "…");
            }
            else
            {
                _syncProgressRows[index].SetState("待機", "");
            }
        }
    }

    private void UpdateStoreImportProgressRows(StoreImportProgress progress)
    {
        if (_storeImportProgressRows.Count == 0 || progress.TotalItems == 0)
        {
            return;
        }

        var completedItems = Math.Clamp(progress.CompletedItems, 0, _storeImportProgressRows.Count);
        var currentIndex = progress.CompletedItems < progress.TotalItems
            ? Math.Clamp(progress.CurrentItemNumber - 1, 0, _storeImportProgressRows.Count - 1)
            : -1;

        for (var index = 0; index < _storeImportProgressRows.Count; index++)
        {
            if (index < completedItems)
            {
                _storeImportProgressRows[index].SetState("完了", "✓");
            }
            else if (index == currentIndex)
            {
                _storeImportProgressRows[index].SetState("処理中", "…");
            }
            else
            {
                _storeImportProgressRows[index].SetState("待機", "");
            }
        }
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

        public string Title => Metadata?.WorkTitle ?? "手入力";
        public string Creator => Metadata?.CreatorName ?? "候補を使わず、右側の入力内容で取り込みます";
        public string SourceText => Metadata?.Source ?? "手入力";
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
                    return "ワーク、クリエイターを手入力します。";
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
                    : $"{Metadata.Tracks.Count} トラック");
                if (Metadata.DiscTotal > 1)
                {
                    parts.Add($"ディスク {Metadata.DiscNumber}/{Metadata.DiscTotal}");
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

    private sealed record LocalFileImportPlan(
        string SourcePath,
        string SourceName,
        IReadOnlyList<LocalFileImportTrack> AudioFiles,
        IReadOnlyList<string> CompanionFiles);

    private sealed record LocalImportTrackPreview(
        int TrackNumber,
        string ImportTitle,
        string SourceTitle)
    {
        public string NumberText => TrackNumber.ToString("00");
    }

    private sealed record DlsiteDownloadAttachResult(
        int WorksUpdated,
        int TracksAdded,
        int MissingDownloads,
        int UnsupportedDownloads,
        int DuplicateAudioSkipped,
        int AlreadyRegisteredDownloads,
        IReadOnlyList<StoreArchiveCleanupTarget> ArchiveCleanupTargets,
        IReadOnlyList<StoreTrackImportDiagnosticItem> Diagnostics);

    private sealed record StoreTrackImportBuildResult(
        IReadOnlyList<LibraryTrack> Tracks,
        string? ArchiveManifestPath,
        int DuplicateAudioSkipped,
        StoreTrackImportDiagnosticItem Diagnostics);

    private sealed record StoreCoverDownloadCandidate(
        int Index,
        StoreWorkMetadata Metadata,
        LibraryWork Work);

    private sealed record StoreCoverDownloadResult(
        int Index,
        LibraryWork Work,
        string CoverPath);

    private sealed record StoreTrackImportDiagnosticReport(
        DateTimeOffset GeneratedAt,
        string ProviderId,
        string ProviderLabel,
        int TotalCandidates,
        int WorksUpdated,
        int TracksAdded,
        int MissingDownloads,
        int UnsupportedDownloads,
        int DuplicateAudioSkipped,
        int RemovedArchiveCount,
        long RemovedArchiveBytes,
        int FailedRemovalCount,
        StoreTrackImportDiagnosticTotals Totals,
        IReadOnlyList<StoreTrackImportDiagnosticItem> SlowestItems,
        IReadOnlyList<StoreTrackCopyTiming> SlowestCopies,
        IReadOnlyList<StoreTrackImportDiagnosticItem> Items);

    private sealed record StoreTrackImportDiagnosticTotals(
        int ItemCount,
        int ImportedCount,
        int SkippedCount,
        int UnsupportedCount,
        int ExceptionCount,
        long TotalMs,
        long ListDownloadFilesMs,
        long ReadArchivesMs,
        long ClassifyMs,
        long ManifestMs,
        long CopyMs,
        long AddTracksMs);

    private sealed record StoreTrackImportDiagnosticItem(
        string SourceKind,
        string ExternalWorkId,
        string WorkId,
        string Status,
        string Reason,
        int CompletedFileCount,
        int ZipFileCount,
        int DirectAudioFileCount,
        int ArchiveEntryCount,
        int ImportSourceCount,
        int SelectedSourceCount,
        int DuplicateAudioSkipped,
        int TrackCount,
        long TotalMs,
        long ListDownloadFilesMs,
        long ReadArchivesMs,
        long ClassifyMs,
        long ManifestMs,
        long CopyMs,
        long AddTracksMs,
        string? Error,
        IReadOnlyList<StoreTrackCopyTiming> SlowCopies)
    {
        public static StoreTrackImportDiagnosticItem Skipped(
            StoreWorkMetadata metadata,
            string workId,
            string reason,
            long totalMs)
        {
            return new StoreTrackImportDiagnosticItem(
                metadata.SourceKind,
                metadata.ExternalWorkId,
                workId,
                "skipped",
                reason,
                0,
                0,
                0,
                0,
                0,
                0,
                0,
                0,
                totalMs,
                0,
                0,
                0,
                0,
                0,
                0,
                null,
                []);
        }
    }

    private sealed record StoreTrackCopyTiming(
        int TrackNumber,
        string SourceType,
        string DisplayName,
        long ByteLength,
        long ElapsedMs)
    {
        public string SourceKind { get; init; } = "";
        public string ExternalWorkId { get; init; } = "";
    }

    private sealed record StoreArchiveImportManifest(
        string SourceKind,
        string ExternalWorkId,
        string ArchiveFileName,
        long ArchiveByteLength,
        DateTimeOffset ImportedAt,
        IReadOnlyList<StoreArchiveImportEntry> Entries);

    private sealed record StoreArchiveImportEntry(
        string Path,
        string Extension,
        long ByteLength,
        long CompressedByteLength,
        DateTimeOffset? LastModified,
        string ContentKey,
        bool Selected,
        string Reason);

    private sealed record StoreArchiveCleanupTarget(
        string SourceKind,
        string ExternalWorkId,
        string DownloadDirectory,
        string WorkId,
        int TrackCount,
        int DuplicateAudioSkipped,
        string ArchiveManifestPath);

    private sealed record StoreArchiveCleanupResult(
        int RemovedArchiveCount,
        long RemovedArchiveBytes,
        int FailedRemovalCount)
    {
        public static StoreArchiveCleanupResult Empty { get; } = new(0, 0, 0);
    }

    private sealed record StoreArchiveConsumedMarker(
        string Status,
        string SourceKind,
        string ExternalWorkId,
        string WorkId,
        int TrackCount,
        int DuplicateAudioSkipped,
        string ArchiveManifestPath,
        int RemovedArchiveCount,
        long RemovedArchiveBytes,
        DateTimeOffset ConsumedAt);

    private sealed record StoreImportModeOption(
        string Label,
        string Description,
        bool RefreshCandidates,
        bool DownloadAudio)
    {
        public override string ToString() => Label;
    }

    private sealed record StoreDownloadBatch(
        IReadOnlySet<string> DownloadedExternalWorkIds,
        int Attempted);

    private sealed record StoreRegisteredWorkIds(
        string SourceKind,
        DateTimeOffset GeneratedAt,
        IReadOnlyList<string> ExternalWorkIds);

    private sealed record StoreProviderOption(
        string Id,
        string Label,
        string LibraryUrl)
    {
        public override string ToString() => Label;
    }

    private sealed record StoreBrowserCommandResult(
        int ExitCode,
        string StandardOutput,
        string StandardError)
    {
        public string GetDisplayOutput()
        {
            var lines = new[] { StandardOutput, StandardError }
                .SelectMany(value => value.Split([Environment.NewLine, "\n", "\r"], StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries))
                .Select(FormatStoreBrowserOutputLine)
                .Where(value => !string.IsNullOrWhiteSpace(value))
                .Distinct(StringComparer.Ordinal)
                .TakeLast(12)
                .ToList();
            var combined = string.Join(Environment.NewLine, lines);
            if (string.IsNullOrWhiteSpace(combined))
            {
                return "ストア連携コマンドが失敗しました。詳細は local/store-browser 配下の manifest を確認してください。";
            }

            if (combined.Length <= 2000)
            {
                return combined;
            }

            return combined[^2000..];
        }
    }

    private static string? FormatStoreBrowserOutputLine(string line)
    {
        var trimmed = line.Trim();
        if (string.IsNullOrWhiteSpace(trimmed) ||
            trimmed.StartsWith("PROGRESS_JSON ", StringComparison.Ordinal) ||
            trimmed is "{" or "}" or "[" or "]" ||
            trimmed.StartsWith("\"", StringComparison.Ordinal) ||
            trimmed.StartsWith("at ", StringComparison.Ordinal) ||
            trimmed.StartsWith("====", StringComparison.Ordinal))
        {
            return null;
        }

        if (trimmed.Contains("split_download_page", StringComparison.OrdinalIgnoreCase))
        {
            return "分割ダウンロードのためスキップしました。";
        }

        if (trimmed.Contains("blank_page_no_download", StringComparison.OrdinalIgnoreCase))
        {
            return "ダウンロードページが空白のまま応答しなかったためスキップしました。";
        }

        if (trimmed.Contains("already_downloaded", StringComparison.OrdinalIgnoreCase))
        {
            return "既にダウンロード済みの候補はスキップしました。";
        }

        if (trimmed.Contains("already_imported", StringComparison.OrdinalIgnoreCase))
        {
            return "既に取り込み済みの候補は再ダウンロードしませんでした。";
        }

        if (trimmed.Contains("already_registered", StringComparison.OrdinalIgnoreCase))
        {
            return "既にTrack登録済みの候補は再ダウンロードしませんでした。";
        }

        if (trimmed.Contains("Target page, context or browser has been closed", StringComparison.OrdinalIgnoreCase))
        {
            return "ストア用ブラウザが閉じられたため処理を中断しました。";
        }

        if (trimmed.Contains("Timeout", StringComparison.OrdinalIgnoreCase) &&
            trimmed.Contains("download", StringComparison.OrdinalIgnoreCase))
        {
            return "ダウンロード開始を待機しましたが応答がありませんでした。";
        }

        if (LooksLikeJsonLine(trimmed))
        {
            return null;
        }

        return trimmed.Length <= 240 ? trimmed : trimmed[..240] + "...";
    }

    private static bool LooksLikeJsonLine(string value)
    {
        var trimmed = value.TrimStart();
        return trimmed.StartsWith("{", StringComparison.Ordinal) ||
            trimmed.StartsWith("}", StringComparison.Ordinal) ||
            trimmed.StartsWith("[", StringComparison.Ordinal) ||
            trimmed.StartsWith("]", StringComparison.Ordinal) ||
            trimmed.Contains("\":", StringComparison.Ordinal);
    }

    private sealed record StoreBrowserProgressEvent(
        string Phase,
        int Current,
        int Total,
        string ExternalWorkId,
        string Status,
        string Reason);

    private sealed record StoreImportProgress(
        int CurrentItemNumber,
        int CompletedItems,
        int TotalItems,
        string Operation,
        string CurrentTitle,
        string Detail)
    {
        public string? BadgeText { get; init; }
    }

    private sealed record PendingDeletedWork(LibraryWork Work, int Index);

    private sealed record WorkDeleteStats(int AssetCount, string LocalFileSizeText);

    private sealed record SyncPlanRow(string Operation, string Title, string Detail);

    private enum AppDialogResult
    {
        Primary,
        Secondary,
        Close
    }

    private sealed class SyncProgressRow(
        string operation,
        string title,
        string detail) : INotifyPropertyChanged
    {
        private string _stateGlyph = "";
        private string _stateText = "待機";

        public string Operation { get; } = operation;
        public string Title { get; } = title;
        public string Detail { get; } = detail;
        public string StateGlyph
        {
            get => _stateGlyph;
            private set
            {
                if (_stateGlyph == value)
                {
                    return;
                }

                _stateGlyph = value;
                PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(StateGlyph)));
            }
        }

        public string StateText
        {
            get => _stateText;
            private set
            {
                if (_stateText == value)
                {
                    return;
                }

                _stateText = value;
                PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(StateText)));
            }
        }

        public event PropertyChangedEventHandler? PropertyChanged;

        public void SetState(string stateText, string stateGlyph)
        {
            StateText = stateText;
            StateGlyph = stateGlyph;
        }
    }

    private sealed class InlineProgress<T>(Action<T> report) : IProgress<T>
    {
        public void Report(T value)
        {
            report(value);
        }
    }

    private sealed class TrackTitleAnimationState(
        ScrollViewer viewport,
        TextBlock titleText,
        TranslateTransform translate,
        double scrollDistance,
        double scrollSpeedPixelsPerSecond,
        Microsoft.UI.Dispatching.DispatcherQueueTimer timer)
    {
        private static readonly TimeSpan InitialDelay = TimeSpan.FromMilliseconds(900);
        private static readonly TimeSpan EndPause = TimeSpan.FromMilliseconds(850);
        private static readonly TimeSpan FadeOutDuration = TimeSpan.FromMilliseconds(220);
        private static readonly TimeSpan FadeInDuration = TimeSpan.FromMilliseconds(260);
        private static readonly TimeSpan RestartDelay = TimeSpan.FromMilliseconds(900);

        private readonly TimeSpan _scrollDuration = TimeSpan.FromMilliseconds(Math.Max(1, scrollDistance / scrollSpeedPixelsPerSecond * 1000));
        private DateTimeOffset _startedAt;
        private bool _timerFailureLogged;

        public void Start()
        {
            _startedAt = DateTimeOffset.UtcNow;
            timer.Interval = TimeSpan.FromMilliseconds(16);
            timer.Tick += Timer_Tick;
            timer.Start();
            ApplyFrame(0);
        }

        public void Stop()
        {
            timer.Stop();
            timer.Tick -= Timer_Tick;
            translate.X = 0;
            titleText.Opacity = 1;
        }

        private void Timer_Tick(Microsoft.UI.Dispatching.DispatcherQueueTimer sender, object args)
        {
            try
            {
                if (viewport.ActualWidth <= 0)
                {
                    return;
                }

                var cycleDuration = InitialDelay + _scrollDuration + EndPause + FadeOutDuration + FadeInDuration + RestartDelay;
                var elapsed = (DateTimeOffset.UtcNow - _startedAt).TotalMilliseconds % cycleDuration.TotalMilliseconds;
                ApplyFrame(elapsed);
            }
            catch (Exception ex)
            {
                if (!_timerFailureLogged)
                {
                    _timerFailureLogged = true;
                    AppLog.Error("Track title animation timer failed", ex);
                }
            }
        }

        private void ApplyFrame(double elapsedMilliseconds)
        {
            if (elapsedMilliseconds < InitialDelay.TotalMilliseconds)
            {
                SetFrame(0, 1);
                return;
            }

            elapsedMilliseconds -= InitialDelay.TotalMilliseconds;
            if (elapsedMilliseconds < _scrollDuration.TotalMilliseconds)
            {
                SetFrame(-scrollDistance * (elapsedMilliseconds / _scrollDuration.TotalMilliseconds), 1);
                return;
            }

            elapsedMilliseconds -= _scrollDuration.TotalMilliseconds;
            if (elapsedMilliseconds < EndPause.TotalMilliseconds)
            {
                SetFrame(-scrollDistance, 1);
                return;
            }

            elapsedMilliseconds -= EndPause.TotalMilliseconds;
            if (elapsedMilliseconds < FadeOutDuration.TotalMilliseconds)
            {
                SetFrame(-scrollDistance, 1 - elapsedMilliseconds / FadeOutDuration.TotalMilliseconds);
                return;
            }

            elapsedMilliseconds -= FadeOutDuration.TotalMilliseconds;
            if (elapsedMilliseconds < FadeInDuration.TotalMilliseconds)
            {
                SetFrame(0, elapsedMilliseconds / FadeInDuration.TotalMilliseconds);
                return;
            }

            SetFrame(0, 1);
        }

        private void SetFrame(double x, double opacity)
        {
            translate.X = x;
            titleText.Opacity = Math.Clamp(opacity, 0, 1);
        }
    }

    private sealed record WorkKindOption(string Value, string Label)
    {
        public override string ToString() => Label;
    }

    private sealed record CreatorEditorRow(
        FrameworkElement Container,
        TextBox NameBox);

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
