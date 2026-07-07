using Audixa.Desktop.Models;
using Google.Apis.Auth.OAuth2;
using Google.Apis.Auth.OAuth2.Flows;
using Google.Apis.Drive.v3;
using Google.Apis.Services;
using Google.Apis.Util.Store;
using Windows.System;
using DriveFile = Google.Apis.Drive.v3.Data.File;

namespace Audixa.Desktop.Services;

public sealed record GoogleDriveAccountInfo(string DisplayName, string EmailAddress)
{
    public string Label => string.IsNullOrWhiteSpace(DisplayName) || string.Equals(DisplayName, EmailAddress, StringComparison.OrdinalIgnoreCase)
        ? EmailAddress
        : $"{DisplayName} <{EmailAddress}>";
}

public sealed class GoogleDriveAssetStore
{
    private readonly DesktopSyncOptions _options;
    private DriveService? _driveService;
    private string? _rootFolderId;

    public GoogleDriveAssetStore(DesktopSyncOptions options)
    {
        _options = options;
    }

    public async Task<string> UploadAssetAsync(
        LibraryWork work,
        LibraryAsset asset,
        IProgress<string>? progress = null,
        CancellationToken cancellationToken = default)
    {
        if (!string.IsNullOrWhiteSpace(asset.DriveFileId))
        {
            return asset.DriveFileId;
        }

        if (!File.Exists(asset.Path))
        {
            throw new FileNotFoundException("Asset file was not found.", asset.Path);
        }

        var service = await GetDriveServiceAsync(cancellationToken);
        var rootFolderId = await GetRootFolderIdAsync(service, cancellationToken);
        var workFolderId = await FindOrCreateFolderAsync(service, rootFolderId, GetWorkFolderName(work), cancellationToken);
        asset.FileName = string.IsNullOrWhiteSpace(asset.FileName) ? Path.GetFileName(asset.Path) : asset.FileName;
        asset.ByteLength = new FileInfo(asset.Path).Length;

        progress?.Report($"Google Driveへアップロード中: {asset.FileName}");
        await using var stream = File.OpenRead(asset.Path);
        var metadata = new DriveFile
        {
            Name = asset.FileName,
            Parents = [workFolderId]
        };
        var request = service.Files.Create(metadata, stream, ResolveContentType(asset.Path));
        request.Fields = "id,name,size";
        var result = await request.UploadAsync(cancellationToken);
        if (result.Exception is not null)
        {
            throw result.Exception;
        }

        asset.DriveFileId = request.ResponseBody?.Id
            ?? throw new InvalidOperationException("Google Drive did not return a file id.");
        return asset.DriveFileId;
    }

    public async Task<GoogleDriveAccountInfo> GetAccountInfoAsync(CancellationToken cancellationToken = default)
    {
        var service = await GetDriveServiceAsync(cancellationToken);
        return await GetAccountInfoAsync(service, cancellationToken);
    }

    public async Task<GoogleDriveAccountInfo> SelectAccountAsync(CancellationToken cancellationToken = default)
    {
        var service = await GetDriveServiceAsync(cancellationToken, forceAccountSelection: true);
        return await GetAccountInfoAsync(service, cancellationToken);
    }

    private static async Task<GoogleDriveAccountInfo> GetAccountInfoAsync(DriveService service, CancellationToken cancellationToken)
    {
        var request = service.About.Get();
        request.Fields = "user(displayName,emailAddress)";
        var about = await request.ExecuteAsync(cancellationToken);
        var user = about.User;
        var email = string.IsNullOrWhiteSpace(user?.EmailAddress)
            ? "Googleアカウント"
            : user.EmailAddress.Trim();
        var name = string.IsNullOrWhiteSpace(user?.DisplayName)
            ? email
            : user.DisplayName.Trim();
        return new GoogleDriveAccountInfo(name, email);
    }

    public static bool HasSavedAccount()
    {
        var path = TokenStorePath();
        return Directory.Exists(path) && Directory.EnumerateFiles(path, "*", SearchOption.AllDirectories).Any();
    }

    public static void ClearSavedAccount()
    {
        var path = TokenStorePath();
        if (Directory.Exists(path))
        {
            Directory.Delete(path, recursive: true);
        }
    }

    public static SavedAccountBackup BackupSavedAccount()
    {
        var sourcePath = TokenStorePath();
        var backupPath = Path.Combine(Path.GetTempPath(), "Audixa", "google-token-store-backups", Guid.NewGuid().ToString("n"));
        if (Directory.Exists(sourcePath))
        {
            CopyDirectory(sourcePath, backupPath);
        }

        return new SavedAccountBackup(sourcePath, backupPath, Directory.Exists(backupPath));
    }

    private async Task<DriveService> GetDriveServiceAsync(CancellationToken cancellationToken, bool forceAccountSelection = false)
    {
        if (_driveService is not null && !forceAccountSelection)
        {
            return _driveService;
        }

        var secrets = new ClientSecrets
        {
            ClientId = _options.GoogleClientId,
            ClientSecret = _options.GoogleClientSecret
        };
        var tokenStorePath = TokenStorePath();
        var initializer = new GoogleAuthorizationCodeFlow.Initializer
        {
            ClientSecrets = secrets,
            Prompt = forceAccountSelection ? "select_account" : null
        };
        var credential = await GoogleWebAuthorizationBroker.AuthorizeAsync(
            initializer,
            [DriveService.Scope.DriveFile],
            "audixa-desktop",
            usePkce: true,
            taskCancellationToken: cancellationToken,
            dataStore: new FileDataStore(tokenStorePath, fullPath: true),
            codeReceiver: new WinUiLocalServerCodeReceiver());

        _driveService = new DriveService(new BaseClientService.Initializer
        {
            HttpClientInitializer = credential,
            ApplicationName = "Audixa"
        });
        return _driveService;
    }

    private static string TokenStorePath()
    {
        return Path.Combine(
            AudixaPaths.DataRoot,
            "google-token-store");
    }

    private static void CopyDirectory(string sourcePath, string destinationPath)
    {
        Directory.CreateDirectory(destinationPath);
        foreach (var sourceFilePath in Directory.EnumerateFiles(sourcePath))
        {
            File.Copy(sourceFilePath, Path.Combine(destinationPath, Path.GetFileName(sourceFilePath)), overwrite: true);
        }

        foreach (var sourceDirectoryPath in Directory.EnumerateDirectories(sourcePath))
        {
            CopyDirectory(sourceDirectoryPath, Path.Combine(destinationPath, Path.GetFileName(sourceDirectoryPath)));
        }
    }

    private async Task<string> GetRootFolderIdAsync(DriveService service, CancellationToken cancellationToken)
    {
        if (!string.IsNullOrWhiteSpace(_rootFolderId))
        {
            return _rootFolderId;
        }

        _rootFolderId = await FindOrCreateFolderAsync(service, "root", _options.GoogleDriveRootFolderName, cancellationToken);
        return _rootFolderId;
    }

    private static async Task<string> FindOrCreateFolderAsync(
        DriveService service,
        string parentId,
        string folderName,
        CancellationToken cancellationToken)
    {
        var list = service.Files.List();
        list.Q = $"mimeType = 'application/vnd.google-apps.folder' and name = '{EscapeDriveQuery(folderName)}' and '{EscapeDriveQuery(parentId)}' in parents and trashed = false";
        list.Fields = "files(id,name)";
        list.PageSize = 1;
        var existing = await list.ExecuteAsync(cancellationToken);
        var folder = existing.Files?.FirstOrDefault();
        if (!string.IsNullOrWhiteSpace(folder?.Id))
        {
            return folder.Id;
        }

        var create = service.Files.Create(new DriveFile
        {
            Name = folderName,
            MimeType = "application/vnd.google-apps.folder",
            Parents = [parentId]
        });
        create.Fields = "id";
        var created = await create.ExecuteAsync(cancellationToken);
        return created.Id;
    }

    private static string GetWorkFolderName(LibraryWork work)
    {
        return $"{CloudSyncService.GetWorkId(work)} - {SanitizeDriveName(work.WorkTitle)}";
    }

    private static string EscapeDriveQuery(string value)
    {
        return value.Replace("\\", "\\\\", StringComparison.Ordinal).Replace("'", "\\'", StringComparison.Ordinal);
    }

    private static string SanitizeDriveName(string value)
    {
        var invalid = Path.GetInvalidFileNameChars();
        var sanitized = new string(value.Select(character => invalid.Contains(character) ? '_' : character).ToArray()).Trim();
        return string.IsNullOrWhiteSpace(sanitized) ? "Untitled work" : sanitized;
    }

    private static string ResolveContentType(string path)
    {
        return Path.GetExtension(path).ToLowerInvariant() switch
        {
            ".flac" => "audio/flac",
            ".opus" => "audio/ogg",
            ".ogg" => "audio/ogg",
            ".mp3" => "audio/mpeg",
            ".m4a" => "audio/mp4",
            ".wav" => "audio/wav",
            ".jpg" or ".jpeg" => "image/jpeg",
            ".png" => "image/png",
            ".webp" => "image/webp",
            _ => "application/octet-stream"
        };
    }

    private sealed class WinUiLocalServerCodeReceiver : LocalServerCodeReceiver
    {
        protected override bool OpenBrowser(string url)
        {
            try
            {
                if (Launcher.LaunchUriAsync(new Uri(url)).AsTask().GetAwaiter().GetResult())
                {
                    return true;
                }
            }
            catch
            {
            }

            try
            {
                if (base.OpenBrowser(url))
                {
                    return true;
                }
            }
            catch
            {
            }

            throw new InvalidOperationException("Googleログイン用のブラウザを開けませんでした。Windowsの既定のブラウザ設定を確認してください。");
        }
    }

    public sealed class SavedAccountBackup : IDisposable
    {
        private readonly string _sourcePath;
        private readonly string _backupPath;
        private readonly bool _hasBackup;
        private bool _completed;

        internal SavedAccountBackup(string sourcePath, string backupPath, bool hasBackup)
        {
            _sourcePath = sourcePath;
            _backupPath = backupPath;
            _hasBackup = hasBackup;
        }

        public void Commit()
        {
            _completed = true;
        }

        public void Restore()
        {
            if (!_hasBackup)
            {
                return;
            }

            if (Directory.Exists(_sourcePath))
            {
                Directory.Delete(_sourcePath, recursive: true);
            }

            CopyDirectory(_backupPath, _sourcePath);
            _completed = true;
        }

        public void Dispose()
        {
            if (!_completed)
            {
                Restore();
            }

            if (Directory.Exists(_backupPath))
            {
                Directory.Delete(_backupPath, recursive: true);
            }
        }
    }
}
