using System.Collections.ObjectModel;
using System.ComponentModel;
using System.Runtime.InteropServices;
using Audixa.Desktop.Models;
using Microsoft.Win32.SafeHandles;

namespace Audixa.Desktop.Services;

public sealed record CompactDiscDrive(
    string DriveLetter,
    string DisplayName,
    int AudioTrackCount,
    TimeSpan TotalDuration,
    CdTableOfContents TableOfContents)
{
    public override string ToString() => DisplayName;
}

public sealed record CdRipRequest(
    CompactDiscDrive Drive,
    string WorkTitle,
    string CreatorName,
    string WorkKind,
    IReadOnlyList<string> Tags,
    string DestinationDirectory,
    DiscMetadata? Metadata = null,
    CdRipControl? Control = null);

public sealed class CdRipControl : IDisposable
{
    private readonly ManualResetEventSlim _pauseGate = new(initialState: true);

    public bool IsPaused { get; private set; }

    public void Pause()
    {
        IsPaused = true;
        _pauseGate.Reset();
    }

    public void Resume()
    {
        IsPaused = false;
        _pauseGate.Set();
    }

    public void WaitIfPaused(CancellationToken cancellationToken)
    {
        _pauseGate.Wait(cancellationToken);
    }

    public void Dispose()
    {
        _pauseGate.Dispose();
    }
}

public sealed record CdRipProgress(
    string Message,
    double Percent,
    int? TrackNumber = null,
    int? TrackCount = null,
    string? TrackTitle = null);

internal sealed record CdTrackToc(int Number, int StartLba, int EndLba)
{
    public int SectorCount => Math.Max(0, EndLba - StartLba);
    public int DurationSeconds => SectorCount / CdRippingService.CdFramesPerSecond;
}

public sealed class CdRippingService
{
    public const int CdFramesPerSecond = 75;

    private const int RawSectorSize = 2352;
    private const int LogicalSectorSize = 2048;
    private const uint IoctlCdromReadToc = 0x00024000;
    private const uint IoctlCdromRawRead = 0x0002403E;
    private const uint GenericRead = 0x80000000;
    private const uint FileShareRead = 0x00000001;
    private const uint FileShareWrite = 0x00000002;
    private const uint OpenExisting = 3;

    public IReadOnlyList<CompactDiscDrive> GetAudioDiscDrives()
    {
        var drives = new List<CompactDiscDrive>();
        AppLog.Info("CD drive discovery started");

        foreach (var drive in DriveInfo.GetDrives().Where(drive => drive.DriveType == DriveType.CDRom))
        {
            try
            {
                using var handle = OpenDrive(drive.Name);
                var tracks = ReadAudioTracks(handle);
                if (tracks.Count == 0)
                {
                    continue;
                }

                var duration = TimeSpan.FromSeconds(tracks.Sum(track => track.DurationSeconds));
                var tableOfContents = CreateTableOfContents(tracks);
                drives.Add(new CompactDiscDrive(
                    NormalizeDriveLetter(drive.Name),
                    $"{NormalizeDriveLetter(drive.Name)} オーディオCD · {tracks.Count} トラック · {FormatDuration(duration)}",
                    tracks.Count,
                    duration,
                    tableOfContents));
            }
            catch (Exception ex)
            {
                // Empty trays and data-only discs commonly fail TOC reads; they are not importable audio discs.
                AppLog.Warn("CD drive discovery skipped drive", ex, new Dictionary<string, object?>
                {
                    ["driveName"] = drive.Name,
                    ["driveType"] = drive.DriveType
                });
            }
        }

        AppLog.Info("CD drive discovery completed", new Dictionary<string, object?>
        {
            ["audioDriveCount"] = drives.Count,
            ["audioTrackCount"] = drives.Sum(drive => drive.AudioTrackCount)
        });
        return drives;
    }

    public async Task<LibraryWork> RipAsync(
        CdRipRequest request,
        IProgress<CdRipProgress>? progress = null,
        CancellationToken cancellationToken = default)
    {
        ArgumentException.ThrowIfNullOrWhiteSpace(request.WorkTitle);
        ArgumentException.ThrowIfNullOrWhiteSpace(request.CreatorName);

        await Task.Yield();
        var workId = Path.GetFileName(request.DestinationDirectory);
        AppLog.Info("CD rip started", new Dictionary<string, object?>
        {
            ["workId"] = workId,
            ["workTitle"] = request.WorkTitle,
            ["workKind"] = request.WorkKind,
            ["creatorName"] = request.CreatorName,
            ["sourceDrive"] = request.Drive.DriveLetter,
            ["destinationDirectory"] = request.DestinationDirectory,
            ["requestedTrackCount"] = request.Drive.AudioTrackCount,
            ["metadataSourceId"] = request.Metadata?.SourceId
        });

        try
        {
            using var handle = OpenDrive(request.Drive.DriveLetter);
            var tracks = ReadAudioTracks(handle);
            if (tracks.Count == 0)
            {
                throw new InvalidOperationException("このディスクには取り込めるCD-DA音声トラックがありません。");
            }

            Directory.CreateDirectory(request.DestinationDirectory);

            var work = new LibraryWork
            {
                Id = workId,
                WorkTitle = request.WorkTitle.Trim(),
                WorkKind = NormalizeWorkKind(request.WorkKind),
                CreatorName = request.CreatorName.Trim(),
                Creators =
                [
                    new LibraryCreator
                    {
                        Name = request.CreatorName.Trim()
                    }
                ],
                Tags = new ObservableCollection<string>(NormalizeTags(request.Tags)),
                SourceKind = "cd",
                Genre = request.Metadata?.Genre,
                Year = request.Metadata?.ReleaseYear,
                ImportedAt = DateTimeOffset.Now,
                SourceDrive = request.Drive.DriveLetter,
                Tracks = new ObservableCollection<LibraryTrack>()
            };

            var totalSectors = tracks.Sum(track => track.SectorCount);
            var rippedSectors = 0;

            for (var index = 0; index < tracks.Count; index++)
            {
                var track = tracks[index];
                cancellationToken.ThrowIfCancellationRequested();

                var metadataTrack = request.Metadata?.Tracks.FirstOrDefault(candidate => candidate.TrackNumber == track.Number);
                var title = NormalizeRequired(metadataTrack?.Title, $"トラック {track.Number:00}");
                var creatorName = NormalizeRequired(metadataTrack?.CreatorName, request.CreatorName.Trim());
                var fileName = $"{track.Number:00} - {SanitizeFileName(title)}.wav";
                var wavPath = Path.Combine(request.DestinationDirectory, fileName);
                var displayTrackNumber = index + 1;

                AppLog.Info("CD track rip started", new Dictionary<string, object?>
                {
                    ["workId"] = work.Id,
                    ["workTitle"] = work.WorkTitle,
                    ["trackNumber"] = track.Number,
                    ["displayTrackNumber"] = displayTrackNumber,
                    ["trackCount"] = tracks.Count,
                    ["trackTitle"] = title,
                    ["assetPath"] = wavPath,
                    ["durationSeconds"] = track.DurationSeconds,
                    ["sectorCount"] = track.SectorCount
                });

                try
                {
                    progress?.Report(new CdRipProgress(
                    $"{title} を取り込み中",
                    totalSectors == 0 ? 0 : (double)rippedSectors / totalSectors,
                    displayTrackNumber,
                    tracks.Count,
                    title));

                    RipTrackWithRetry(handle, track, wavPath, sectorsRead =>
                    {
                        request.Control?.WaitIfPaused(cancellationToken);
                        rippedSectors += sectorsRead;
                        progress?.Report(new CdRipProgress(
                            $"{title} を取り込み中",
                            totalSectors == 0 ? 0 : Math.Min(0.999, (double)rippedSectors / totalSectors),
                            displayTrackNumber,
                            tracks.Count,
                            title));
                    }, progress, displayTrackNumber, tracks.Count, title, work.Id, request.Control, cancellationToken);

                    ValidateRippedTrack(wavPath);
                    var finalPath = await TryEncodeFlacAsync(wavPath, progress, track.Number, displayTrackNumber, tracks.Count, title, work.Id, cancellationToken);
                    ValidateRippedTrack(finalPath);

                    work.Tracks.Add(new LibraryTrack
                    {
                        DiscNumber = metadataTrack?.DiscNumber ?? 1,
                        TrackNumber = track.Number,
                        Title = title,
                        CreatorName = creatorName,
                        DurationSeconds = track.DurationSeconds,
                        AssetPath = finalPath
                    });

                    AppLog.Info("CD track rip completed", new Dictionary<string, object?>
                    {
                        ["workId"] = work.Id,
                        ["workTitle"] = work.WorkTitle,
                        ["trackNumber"] = track.Number,
                        ["displayTrackNumber"] = displayTrackNumber,
                        ["trackCount"] = tracks.Count,
                        ["trackTitle"] = title,
                        ["assetPath"] = finalPath,
                        ["byteLength"] = new FileInfo(finalPath).Length,
                        ["durationSeconds"] = track.DurationSeconds
                    });
                }
                catch (Exception ex)
                {
                    AppLog.Error("CD track rip failed", ex, new Dictionary<string, object?>
                    {
                        ["workId"] = work.Id,
                        ["workTitle"] = work.WorkTitle,
                        ["trackNumber"] = track.Number,
                        ["displayTrackNumber"] = displayTrackNumber,
                        ["trackCount"] = tracks.Count,
                        ["trackTitle"] = title,
                        ["assetPath"] = wavPath
                    });
                    throw;
                }
            }

            progress?.Report(new CdRipProgress("音声ファイルの保存が完了しました", 1));
            AppLog.Info("CD rip completed", new Dictionary<string, object?>
            {
                ["workId"] = work.Id,
                ["workTitle"] = work.WorkTitle,
                ["sourceDrive"] = request.Drive.DriveLetter,
                ["trackCount"] = work.Tracks.Count,
                ["assetCount"] = work.Tracks.Count,
                ["totalDurationSeconds"] = work.Tracks.Sum(track => track.DurationSeconds)
            });
            return work;
        }
        catch (Exception ex)
        {
            AppLog.Error("CD rip failed", ex, new Dictionary<string, object?>
            {
                ["workId"] = workId,
                ["workTitle"] = request.WorkTitle,
                ["sourceDrive"] = request.Drive.DriveLetter,
                ["destinationDirectory"] = request.DestinationDirectory
            });
            throw;
        }
    }

    public Task<string> ExtractPreviewTrackAsync(
        CompactDiscDrive drive,
        int trackNumber,
        string destinationDirectory,
        IProgress<CdRipProgress>? progress = null,
        CancellationToken cancellationToken = default)
    {
        return Task.Run(() =>
        {
            Directory.CreateDirectory(destinationDirectory);

            var previewPath = Path.Combine(
                destinationDirectory,
                $"{SanitizeFileName(drive.TableOfContents.DiscId)}-{trackNumber:00}.wav");
            if (File.Exists(previewPath) && new FileInfo(previewPath).Length > 44)
            {
                progress?.Report(new CdRipProgress("プレビューを再生できます", 1, trackNumber, drive.AudioTrackCount));
                return previewPath;
            }

            using var handle = OpenDrive(drive.DriveLetter);
            var tracks = ReadAudioTracks(handle);
            var track = tracks.FirstOrDefault(candidate => candidate.Number == trackNumber);
            if (track is null)
            {
                throw new InvalidOperationException($"選択したオーディオCDにトラック {trackNumber:00} が見つかりません。");
            }

            progress?.Report(new CdRipProgress(
                $"トラック {trackNumber:00} のプレビューを準備中",
                0,
                trackNumber,
                tracks.Count));

            var sectorsRead = 0;
            RipTrack(handle, track, previewPath, read =>
            {
                sectorsRead += read;
                progress?.Report(new CdRipProgress(
                    $"トラック {trackNumber:00} のプレビューを準備中",
                    track.SectorCount == 0 ? 0 : Math.Min(0.999, (double)sectorsRead / track.SectorCount),
                    trackNumber,
                    tracks.Count));
            }, control: null, cancellationToken);

            progress?.Report(new CdRipProgress("プレビューを再生できます", 1, trackNumber, tracks.Count));
            return previewPath;
        }, cancellationToken);
    }

    private static void RipTrackWithRetry(
        SafeFileHandle handle,
        CdTrackToc track,
        string filePath,
        Action<int> onSectorsRead,
        IProgress<CdRipProgress>? progress,
        int displayTrackNumber,
        int trackCount,
        string title,
        string workId,
        CdRipControl? control,
        CancellationToken cancellationToken)
    {
        const int maxAttempts = 2;
        for (var attempt = 1; attempt <= maxAttempts; attempt++)
        {
            try
            {
                RipTrack(handle, track, filePath, onSectorsRead, control, cancellationToken);
                return;
            }
            catch (Exception ex) when (attempt < maxAttempts && !cancellationToken.IsCancellationRequested)
            {
                AppLog.Warn("CD track rip retry", ex, new Dictionary<string, object?>
                {
                    ["workId"] = workId,
                    ["trackNumber"] = track.Number,
                    ["displayTrackNumber"] = displayTrackNumber,
                    ["trackCount"] = trackCount,
                    ["trackTitle"] = title,
                    ["assetPath"] = filePath,
                    ["attempt"] = attempt,
                    ["nextAttempt"] = attempt + 1,
                    ["maxAttempts"] = maxAttempts
                });
                progress?.Report(new CdRipProgress(
                    $"{title} の読み取りに失敗したため再試行中",
                    0,
                    displayTrackNumber,
                    trackCount,
                    title));
                if (File.Exists(filePath))
                {
                    File.Delete(filePath);
                }
            }
        }
    }

    private static void RipTrack(
        SafeFileHandle handle,
        CdTrackToc track,
        string filePath,
        Action<int> onSectorsRead,
        CdRipControl? control,
        CancellationToken cancellationToken)
    {
        const int sectorsPerRead = 16;
        var buffer = new byte[RawSectorSize * sectorsPerRead];

        using var output = File.Create(filePath);
        WriteWavHeader(output, 0);

        var remaining = track.SectorCount;
        var currentLba = track.StartLba;
        var audioBytes = 0L;

        while (remaining > 0)
        {
            cancellationToken.ThrowIfCancellationRequested();
            control?.WaitIfPaused(cancellationToken);

            var sectorsToRead = Math.Min(sectorsPerRead, remaining);
            var bytesRead = ReadRawSectors(handle, currentLba, sectorsToRead, buffer);
            if (bytesRead <= 0)
            {
                throw new IOException($"オーディオCDのセクター {currentLba} を読み取れませんでした。");
            }

            output.Write(buffer, 0, bytesRead);
            audioBytes += bytesRead;
            currentLba += sectorsToRead;
            remaining -= sectorsToRead;
            onSectorsRead(sectorsToRead);
        }

        output.Position = 0;
        WriteWavHeader(output, audioBytes);
    }

    private static void ValidateRippedTrack(string filePath)
    {
        var info = new FileInfo(filePath);
        if (!info.Exists || info.Length <= 44)
        {
            throw new IOException($"取り込んだ音声ファイルが空、または無効です: {filePath}");
        }
    }

    private static async Task<string> TryEncodeFlacAsync(
        string wavPath,
        IProgress<CdRipProgress>? progress,
        int trackNumber,
        int displayTrackNumber,
        int trackCount,
        string title,
        string workId,
        CancellationToken cancellationToken)
    {
        var flacPath = Path.ChangeExtension(wavPath, ".flac");
        var encoder = FindExecutable("flac.exe") ?? FindExecutable("flac") ?? FindExecutable("ffmpeg.exe") ?? FindExecutable("ffmpeg");
        if (encoder is null)
        {
            AppLog.Warn("CD encoder fallback to WAV", new Dictionary<string, object?>
            {
                ["workId"] = workId,
                ["trackNumber"] = trackNumber,
                ["displayTrackNumber"] = displayTrackNumber,
                ["trackCount"] = trackCount,
                ["trackTitle"] = title,
                ["assetPath"] = wavPath,
                ["reason"] = "encoder_not_found"
            });
            progress?.Report(new CdRipProgress(
                $"{title} はWAVで保存しました（FLACエンコーダーが見つかりません）",
                1,
                displayTrackNumber,
                trackCount,
                title));
            return wavPath;
        }

        progress?.Report(new CdRipProgress(
            $"{title} をFLACへエンコード中",
            1,
            displayTrackNumber,
            trackCount,
            title));

        var isFfmpeg = Path.GetFileNameWithoutExtension(encoder).Equals("ffmpeg", StringComparison.OrdinalIgnoreCase);
        var arguments = isFfmpeg
            ? $"-y -i \"{wavPath}\" -compression_level 8 \"{flacPath}\""
            : $"-f --best -o \"{flacPath}\" \"{wavPath}\"";
        using var process = new System.Diagnostics.Process
        {
            StartInfo = new System.Diagnostics.ProcessStartInfo
            {
                FileName = encoder,
                Arguments = arguments,
                CreateNoWindow = true,
                UseShellExecute = false,
                RedirectStandardError = true,
                RedirectStandardOutput = true
            }
        };
        process.Start();
        await process.WaitForExitAsync(cancellationToken);
        if (process.ExitCode != 0 || !File.Exists(flacPath) || new FileInfo(flacPath).Length == 0)
        {
            AppLog.Warn("CD encoder fallback to WAV", new Dictionary<string, object?>
            {
                ["workId"] = workId,
                ["trackNumber"] = trackNumber,
                ["displayTrackNumber"] = displayTrackNumber,
                ["trackCount"] = trackCount,
                ["trackTitle"] = title,
                ["assetPath"] = wavPath,
                ["flacPath"] = flacPath,
                ["encoderPath"] = encoder,
                ["exitCode"] = process.ExitCode,
                ["reason"] = File.Exists(flacPath) ? "empty_encoded_file" : "encoder_failed"
            });
            return wavPath;
        }

        File.Delete(wavPath);
        return flacPath;
    }

    private static string? FindExecutable(string executable)
    {
        var paths = (Environment.GetEnvironmentVariable("PATH") ?? string.Empty)
            .Split(Path.PathSeparator, StringSplitOptions.RemoveEmptyEntries);
        return paths
            .Select(path => Path.Combine(path, executable))
            .FirstOrDefault(File.Exists);
    }

    private static IReadOnlyList<CdTrackToc> ReadAudioTracks(SafeFileHandle handle)
    {
        var buffer = new byte[804];
        if (!DeviceIoControl(handle, IoctlCdromReadToc, IntPtr.Zero, 0, buffer, buffer.Length, out var bytesReturned, IntPtr.Zero))
        {
            throw CreateWin32Exception("CDの目次情報を読み取れませんでした。");
        }

        if (bytesReturned < 12)
        {
            return [];
        }

        var entries = Math.Min((bytesReturned - 4) / 8, 100);
        var startsByTrack = new SortedDictionary<int, int>();
        int? leadOut = null;

        for (var i = 0; i < entries; i++)
        {
            var offset = 4 + i * 8;
            var control = buffer[offset + 1] & 0x0F;
            var trackNumber = buffer[offset + 2];
            var lba = MsfToLba(buffer[offset + 5], buffer[offset + 6], buffer[offset + 7]);

            if (trackNumber == 0xAA)
            {
                leadOut = lba;
                continue;
            }

            var isAudio = (control & 0x04) == 0;
            if (isAudio && trackNumber > 0)
            {
                startsByTrack[trackNumber] = lba;
            }
        }

        if (startsByTrack.Count == 0)
        {
            return [];
        }

        var tracks = new List<CdTrackToc>();
        var orderedStarts = startsByTrack.ToArray();
        for (var index = 0; index < orderedStarts.Length; index++)
        {
            var current = orderedStarts[index];
            var end = index + 1 < orderedStarts.Length ? orderedStarts[index + 1].Value : leadOut ?? current.Value;
            if (end > current.Value)
            {
                tracks.Add(new CdTrackToc(current.Key, current.Value, end));
            }
        }

        return tracks;
    }

    private static CdTableOfContents CreateTableOfContents(IReadOnlyList<CdTrackToc> tracks)
    {
        return new CdTableOfContents(
            tracks[0].Number,
            tracks[^1].Number,
            tracks[^1].EndLba + 150,
            tracks.Select(track => track.StartLba + 150).ToList());
    }

    private static int ReadRawSectors(SafeFileHandle handle, int lba, int sectorCount, byte[] buffer)
    {
        var info = new RawReadInfo
        {
            DiskOffset = (long)lba * LogicalSectorSize,
            SectorCount = (uint)sectorCount,
            TrackMode = TrackModeType.Cdda
        };

        if (!DeviceIoControl(handle, IoctlCdromRawRead, ref info, Marshal.SizeOf<RawReadInfo>(), buffer, sectorCount * RawSectorSize, out var bytesReturned, IntPtr.Zero))
        {
            throw CreateWin32Exception("CDの音声セクターを読み取れませんでした。");
        }

        return bytesReturned;
    }

    private static SafeFileHandle OpenDrive(string driveLetter)
    {
        var normalized = NormalizeDriveLetter(driveLetter);
        var handle = CreateFile(
            $@"\\.\" + normalized,
            GenericRead,
            FileShareRead | FileShareWrite,
            IntPtr.Zero,
            OpenExisting,
            0,
            IntPtr.Zero);

        if (handle.IsInvalid)
        {
            throw CreateWin32Exception($"CDドライブ {normalized} を開けませんでした。");
        }

        return handle;
    }

    private static void WriteWavHeader(Stream stream, long audioBytes)
    {
        using var writer = new BinaryWriter(stream, System.Text.Encoding.ASCII, leaveOpen: true);

        writer.Write("RIFF"u8);
        writer.Write((uint)Math.Min(uint.MaxValue, 36 + audioBytes));
        writer.Write("WAVE"u8);
        writer.Write("fmt "u8);
        writer.Write(16u);
        writer.Write((ushort)1);
        writer.Write((ushort)2);
        writer.Write(44100u);
        writer.Write(44100u * 2u * 16u / 8u);
        writer.Write((ushort)(2 * 16 / 8));
        writer.Write((ushort)16);
        writer.Write("data"u8);
        writer.Write((uint)Math.Min(uint.MaxValue, audioBytes));
    }

    private static int MsfToLba(byte minute, byte second, byte frame)
    {
        return Math.Max(0, ((minute * 60) + second) * CdFramesPerSecond + frame - 150);
    }

    private static string NormalizeDriveLetter(string driveName)
    {
        var letter = driveName.Trim();
        if (letter.EndsWith(@"\", StringComparison.Ordinal))
        {
            letter = letter[..^1];
        }

        return letter.EndsWith(':') ? letter : $"{letter}:";
    }

    private static string FormatDuration(TimeSpan duration)
    {
        if (duration.TotalHours >= 1)
        {
            return $"{(int)duration.TotalHours}:{duration.Minutes:00}:{duration.Seconds:00}";
        }

        return $"{(int)duration.TotalMinutes}:{duration.Seconds:00}";
    }

    private static string SanitizeFileName(string value)
    {
        foreach (var invalid in Path.GetInvalidFileNameChars())
        {
            value = value.Replace(invalid, '_');
        }

        return value;
    }

    private static string NormalizeRequired(string? value, string fallback)
    {
        return string.IsNullOrWhiteSpace(value) ? fallback : value.Trim();
    }

    private static string NormalizeWorkKind(string? value)
    {
        return value is "music" or "spoken_word" or "drama" or "asmr" or "audiobook" or "sound_effect" or "other"
            ? value
            : "other";
    }

    private static IEnumerable<string> NormalizeTags(IEnumerable<string> tags)
    {
        return tags
            .Select(tag => tag.Trim())
            .Where(tag => tag.Length > 0)
            .Distinct(StringComparer.CurrentCultureIgnoreCase)
            .OrderBy(tag => tag, StringComparer.CurrentCultureIgnoreCase);
    }

    private static Win32Exception CreateWin32Exception(string message)
    {
        return new Win32Exception(Marshal.GetLastWin32Error(), message);
    }

    [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    private static extern SafeFileHandle CreateFile(
        string lpFileName,
        uint dwDesiredAccess,
        uint dwShareMode,
        IntPtr lpSecurityAttributes,
        uint dwCreationDisposition,
        uint dwFlagsAndAttributes,
        IntPtr hTemplateFile);

    [DllImport("kernel32.dll", SetLastError = true)]
    private static extern bool DeviceIoControl(
        SafeFileHandle hDevice,
        uint dwIoControlCode,
        IntPtr lpInBuffer,
        int nInBufferSize,
        [Out] byte[] lpOutBuffer,
        int nOutBufferSize,
        out int lpBytesReturned,
        IntPtr lpOverlapped);

    [DllImport("kernel32.dll", SetLastError = true)]
    private static extern bool DeviceIoControl(
        SafeFileHandle hDevice,
        uint dwIoControlCode,
        ref RawReadInfo lpInBuffer,
        int nInBufferSize,
        [Out] byte[] lpOutBuffer,
        int nOutBufferSize,
        out int lpBytesReturned,
        IntPtr lpOverlapped);

    [StructLayout(LayoutKind.Sequential)]
    private struct RawReadInfo
    {
        public long DiskOffset;
        public uint SectorCount;
        public TrackModeType TrackMode;
    }

    private enum TrackModeType
    {
        YellowMode2,
        XaForm2,
        Cdda
    }
}
