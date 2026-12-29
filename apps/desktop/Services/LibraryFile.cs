using System.Security.Cryptography;
using System.Text.Json;
using Audixa.Desktop.Models;

namespace Audixa.Desktop.Services;

// Only the desktop uses this journal. A checkpoint replaces one Work in exactly
// one revision of library.json. No catalog, asset or sync API fields are added.
internal sealed class LibraryFile(string rootPath)
{
    private static readonly JsonSerializerOptions Options = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase,
        IgnoreReadOnlyProperties = true
    };

    private readonly SemaphoreSlim _writer = new(1, 1);
    private readonly string _path = Path.Combine(rootPath, "library.json");
    private readonly string _pendingPath = Path.Combine(rootPath, "library.pending.json");
    private readonly Dictionary<string, LibraryWork> _pending = new(StringComparer.Ordinal);
    private HashSet<string> _workIds = [];
    private string? _revision;
    private FileStamp? _libraryStamp;
    private FileStamp? _journalStamp;

    public async Task<List<LibraryWork>> ReadAsync(CancellationToken token)
    {
        await _writer.WaitAsync(token);
        try
        {
            using var lease = AcquireFileLease();
            var bytes = await ReadIfPresentAsync(_path, token);
            var pendingBytes = await ReadIfPresentAsync(_pendingPath, token);
            if (bytes is null)
            {
                if (pendingBytes is not null)
                {
                    throw new InvalidDataException($"途中保存に対応するライブラリがありません: {_path}");
                }

                _revision = null;
                _workIds.Clear();
                _pending.Clear();
                _libraryStamp = _journalStamp = null;
                return [];
            }

            var works = await ReadWorksAsync(bytes, token);
            var revision = Fingerprint(bytes);
            var byId = works.ToDictionary(work => work.Id, StringComparer.Ordinal);
            _pending.Clear();
            if (pendingBytes is not null)
            {
                var journal = JsonSerializer.Deserialize<Journal>(pendingBytes, Options)
                    ?? throw new InvalidDataException($"途中保存を読み込めません: {_pendingPath}");
                if (journal.CommittingRevision == revision)
                {
                    // The main file was replaced just before the process stopped.
                    DeleteCommittedJournal();
                }
                else
                {
                    if (journal.BaseRevision != revision || journal.Works.ValueKind != JsonValueKind.Array ||
                        journal.Works.GetArrayLength() == 0 || journal.WorksRevision != Fingerprint(journal.Works))
                    {
                        throw new InvalidDataException($"途中保存とライブラリの内容が一致しません: {_pendingPath}");
                    }

                    foreach (var element in journal.Works.EnumerateArray())
                    {
                        var work = element.Deserialize<LibraryWork>(Options)
                            ?? throw new InvalidDataException($"途中保存に空の Work があります: {_pendingPath}");
                        if (!byId.ContainsKey(work.Id) || !_pending.TryAdd(work.Id, work.Snapshot()))
                        {
                            throw new InvalidDataException($"途中保存に不明または重複した Work があります: {work.Id} ({_pendingPath})");
                        }

                        byId[work.Id] = work;
                    }
                }
            }

            _revision = revision;
            _libraryStamp = GetStamp(_path);
            _journalStamp = GetStamp(_pendingPath);
            _workIds = byId.Keys.ToHashSet(StringComparer.Ordinal);
            return byId.Values.ToList();
        }
        finally
        {
            _writer.Release();
        }
    }

    public Task SaveCheckpointAsync(LibraryWork work, CancellationToken token)
    {
        var snapshot = work.Snapshot();
        return WriteAsync(async () =>
        {
            if (_revision is null || !_workIds.Contains(snapshot.Id))
            {
                throw new InvalidOperationException($"ライブラリに未登録の Work は途中保存できません: {snapshot.Id}");
            }

            var changes = _pending.Values.Where(item => item.Id != snapshot.Id).Append(snapshot).ToArray();
            await WriteJournalAsync(changes, null, token);
            _pending[snapshot.Id] = snapshot;
        }, token);
    }

    public Task SaveAsync(IEnumerable<LibraryWork> works, CancellationToken token)
    {
        var snapshot = works.Select(work => work.Snapshot()).ToList();
        return WriteAsync(() => SaveSnapshotAsync(snapshot, token), token);
    }

    public Task FlushCheckpointsAsync(CancellationToken token)
    {
        // On normal exit leave a self-contained library.json. Only fold in
        // completed writes, never unsaved edits or an in-progress import.
        return WriteAsync(async () =>
        {
            var bytes = await File.ReadAllBytesAsync(_path, token);
            if (Fingerprint(bytes) != _revision)
            {
                throw new InvalidDataException($"ライブラリが外部で変更されたため途中保存を統合できません: {_path}");
            }

            var works = await ReadWorksAsync(bytes, token);
            await SaveSnapshotAsync(works.Select(work => _pending.GetValueOrDefault(work.Id, work)), token);
        }, token, onlyIfPending: true);
    }

    private async Task<List<LibraryWork>> ReadWorksAsync(byte[] bytes, CancellationToken token)
    {
        // The stream overload also accepts the UTF-8 BOM in older exports.
        using var stream = new MemoryStream(bytes, writable: false);
        return await JsonSerializer.DeserializeAsync<List<LibraryWork>>(stream, Options, token)
            ?? throw new InvalidDataException($"ライブラリが null です: {_path}");
    }

    private async Task SaveSnapshotAsync(IEnumerable<LibraryWork> snapshot, CancellationToken token)
    {
        Directory.CreateDirectory(Path.Combine(rootPath, "Works"));
        var ordered = snapshot.OrderByDescending(work => work.ImportedAt).ToList();
        var ids = ordered.Select(work => work.Id).ToHashSet(StringComparer.Ordinal);
        if (ids.Count != ordered.Count)
        {
            throw new InvalidDataException($"Work IDが重複しているため保存できません: {_path}");
        }

        var bytes = JsonSerializer.SerializeToUtf8Bytes(ordered, Options);
        var revision = Fingerprint(bytes);
        if (_pending.Count > 0)
        {
            // Either revision can be on disk after a crash. Record both before
            // replacing the base so an unrelated file is never overwritten on load.
            await WriteJournalAsync(_pending.Values.ToArray(), revision, token);
        }

        await WriteAtomicAsync(_path, bytes, token);
        _libraryStamp = GetStamp(_path);
        _revision = revision;
        _workIds = ids;
        _pending.Clear();
        DeleteCommittedJournal();
        AppLog.Info("Library save completed", new Dictionary<string, object?>
        {
            ["libraryPath"] = _path,
            ["workCount"] = ordered.Count,
            ["trackCount"] = ordered.Sum(work => work.Tracks.Count),
            ["assetCount"] = ordered.Sum(work => work.Assets.Count),
            ["byteLength"] = bytes.Length
        });
    }

    private async Task WriteAsync(Func<Task> write, CancellationToken token, bool onlyIfPending = false)
    {
        // Queue in caller order before dispatching. No worker enumerates a live
        // ObservableCollection, and a slow position save cannot overtake an edit.
        await _writer.WaitAsync(token).ConfigureAwait(false);
        try
        {
            if (onlyIfPending && _pending.Count == 0)
            {
                return;
            }

            await Task.Run(async () =>
            {
                Directory.CreateDirectory(rootPath);
                using var lease = AcquireFileLease();
                if (_libraryStamp != GetStamp(_path) || _journalStamp != GetStamp(_pendingPath))
                {
                    throw new InvalidDataException($"別の操作でライブラリが変更されました。保存せずに再読み込みしてください: {_path}");
                }

                await write();
            }, token).ConfigureAwait(false);
        }
        catch (Exception ex)
        {
            AppLog.Error("Library save failed", ex, new Dictionary<string, object?> { ["libraryPath"] = _path });
            throw;
        }
        finally
        {
            _writer.Release();
        }
    }

    // Serialize access across desktop instances as well as within this store.
    // Checking timestamps and sizes avoids rereading the entire library for each asset.
    private FileStream AcquireFileLease() => new(
        Path.Combine(rootPath, "library.write.lock"), FileMode.OpenOrCreate,
        FileAccess.ReadWrite, FileShare.None, 1, FileOptions.DeleteOnClose);

    private readonly record struct FileStamp(long Length, DateTime LastWriteTimeUtc);

    private static FileStamp? GetStamp(string path)
    {
        try
        {
            var file = new FileInfo(path);
            return new FileStamp(file.Length, file.LastWriteTimeUtc);
        }
        catch (FileNotFoundException)
        {
            return null;
        }
    }

    private async Task WriteJournalAsync(LibraryWork[] changes, string? committingRevision, CancellationToken token)
    {
        // Check the payload before deserializing it into models with default values.
        var works = JsonSerializer.SerializeToElement(changes, Options);
        var journal = new Journal(_revision!, works, Fingerprint(works), committingRevision);
        await WriteAtomicAsync(_pendingPath, JsonSerializer.SerializeToUtf8Bytes(journal, Options), token);
        _journalStamp = GetStamp(_pendingPath);
    }

    private void DeleteCommittedJournal()
    {
        try
        {
            File.Delete(_pendingPath);
            _journalStamp = null;
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            // CommittingRevision makes the remaining file unambiguous on restart.
            AppLog.Warn("Committed library checkpoint could not be removed", ex);
        }
    }

    private static async Task<byte[]?> ReadIfPresentAsync(string path, CancellationToken token)
    {
        try
        {
            return await File.ReadAllBytesAsync(path, token);
        }
        catch (FileNotFoundException)
        {
            return null;
        }
    }

    private static async Task WriteAtomicAsync(string path, byte[] bytes, CancellationToken token)
    {
        var temp = path + ".tmp";
        await File.WriteAllBytesAsync(temp, bytes, token);
        token.ThrowIfCancellationRequested();
        File.Move(temp, path, overwrite: true);
    }

    private static string Fingerprint(byte[] bytes) => Convert.ToHexString(SHA256.HashData(bytes));

    private static string Fingerprint(JsonElement element) =>
        Fingerprint(JsonSerializer.SerializeToUtf8Bytes(element, Options));

    private sealed record Journal(string BaseRevision, JsonElement Works, string WorksRevision, string? CommittingRevision);
}
