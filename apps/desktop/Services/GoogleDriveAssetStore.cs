using Audixa.Desktop.Models;
using Google.Apis.Auth.OAuth2;
using Google.Apis.Drive.v3;
using Google.Apis.Services;
using Google.Apis.Util.Store;
using DriveFile = Google.Apis.Drive.v3.Data.File;

namespace Audixa.Desktop.Services;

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

    private async Task<DriveService> GetDriveServiceAsync(CancellationToken cancellationToken)
    {
        if (_driveService is not null)
        {
            return _driveService;
        }

        var secrets = new ClientSecrets
        {
            ClientId = _options.GoogleClientId,
            ClientSecret = _options.GoogleClientSecret
        };
        var tokenStorePath = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            "Audixa",
            "google-token-store");
        var credential = await GoogleWebAuthorizationBroker.AuthorizeAsync(
            secrets,
            [DriveService.Scope.DriveFile],
            "audixa-desktop",
            cancellationToken,
            new FileDataStore(tokenStorePath, fullPath: true));

        _driveService = new DriveService(new BaseClientService.Initializer
        {
            HttpClientInitializer = credential,
            ApplicationName = "Audixa"
        });
        return _driveService;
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
}
