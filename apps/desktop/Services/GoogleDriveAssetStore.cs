using Audixa.Desktop.Models;
using Google;
using Google.Apis.Auth.OAuth2;
using Google.Apis.Auth.OAuth2.Flows;
using Google.Apis.Drive.v3;
using Google.Apis.Services;
using Google.Apis.Util.Store;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.Json.Serialization;
using Windows.System;
using DriveFile = Google.Apis.Drive.v3.Data.File;

namespace Audixa.Desktop.Services;

public sealed record GoogleDriveAccountInfo(string DisplayName, string EmailAddress, string? GoogleSubject = null)
{
    public string Label => string.IsNullOrWhiteSpace(DisplayName) || string.Equals(DisplayName, EmailAddress, StringComparison.OrdinalIgnoreCase)
        ? EmailAddress
        : $"{DisplayName} <{EmailAddress}>";
}

internal sealed record GoogleOpenIdUserInfo(
    [property: JsonPropertyName("sub")] string? Subject,
    [property: JsonPropertyName("name")] string? Name,
    [property: JsonPropertyName("email")] string? Email);

public sealed class GoogleDriveAssetStore
{
    private const string DriveFormatVersionFolderName = "v1";
    private const string DriveKeyFileName = "key.bin";
    private const string DriveObjectsFolderName = "objects";
    private static readonly string[] GoogleOauthScopes =
    [
        DriveService.Scope.DriveFile,
        DriveService.Scope.DriveReadonly,
        "openid",
        "email",
        "profile"
    ];
    private static readonly string[] RequiredSavedConsentScopes =
    [
        DriveService.Scope.DriveFile,
        "openid"
    ];

    private readonly DesktopSyncOptions _options;
    private readonly SemaphoreSlim _serviceSemaphore = new(1);
    private readonly SemaphoreSlim _metadataSemaphore = new(1);
    private DriveService? _driveService;
    private UserCredential? _credential;
    private string? _rootFolderId;
    private string? _versionFolderId;
    private byte[]? _driveKey;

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
        AppLog.Info("Google Drive Asset upload started", new Dictionary<string, object?>
        {
            ["workId"] = work.Id,
            ["workTitle"] = work.WorkTitle,
            ["assetId"] = asset.Id,
            ["assetKind"] = asset.Kind,
            ["assetPath"] = asset.Path,
            ["driveFileIdPresent"] = !string.IsNullOrWhiteSpace(asset.DriveFileId)
        });
        var service = await GetDriveServiceAsync(cancellationToken);
        if (!string.IsNullOrWhiteSpace(asset.DriveFileId))
        {
            var existingName = await GetDriveFileNameOrNullAsync(service, asset.DriveFileId, cancellationToken);
            if (EncryptedDriveBlobCodec.IsOpaqueObjectName(existingName))
            {
                await GetExistingDriveKeyAsync(service, cancellationToken);
                AppLog.Info("Google Drive Asset upload skipped; existing encrypted object found", new Dictionary<string, object?>
                {
                    ["workId"] = work.Id,
                    ["assetId"] = asset.Id,
                    ["driveFileIdPresent"] = true
                });
                return asset.DriveFileId;
            }
        }

        if (!File.Exists(asset.Path))
        {
            AppLog.Error("Google Drive Asset upload missing local file", null, new Dictionary<string, object?>
            {
                ["workId"] = work.Id,
                ["assetId"] = asset.Id,
                ["assetPath"] = asset.Path
            });
            throw new FileNotFoundException("Asset file was not found.", asset.Path);
        }

        var key = await GetDriveKeyAsync(service, cancellationToken);
        var objectFolderId = await GetObjectFolderIdAsync(service, asset.Id, cancellationToken);
        asset.FileName = string.IsNullOrWhiteSpace(asset.FileName) ? Path.GetFileName(asset.Path) : asset.FileName;
        asset.ByteLength = new FileInfo(asset.Path).Length;

        progress?.Report($"Google Drive用に暗号化中: {asset.FileName}");
        var encryptedTempPath = Path.Combine(Path.GetTempPath(), "Audixa", "drive-encrypted", $"{Guid.NewGuid():N}.adb");
        Directory.CreateDirectory(Path.GetDirectoryName(encryptedTempPath)!);
        var uploadFailed = false;
        try
        {
            // Keep file reads and CPU work off the dispatcher during parallel transfers.
            await Task.Run(async () =>
            {
                await using var input = File.OpenRead(asset.Path);
                await using var output = File.Create(encryptedTempPath);
                await EncryptedDriveBlobCodec.EncryptAsync(input, output, key, cancellationToken);
            }, cancellationToken);
            AppLog.Info("Google Drive Asset encrypted", new Dictionary<string, object?>
            {
                ["workId"] = work.Id,
                ["assetId"] = asset.Id,
                ["assetPath"] = asset.Path,
                ["byteLength"] = asset.ByteLength,
                ["encryptedTempPath"] = encryptedTempPath,
                ["encryptedByteLength"] = new FileInfo(encryptedTempPath).Length
            });

            progress?.Report($"Google Driveへ暗号化済みアセットをアップロード中: {asset.FileName}");
            await using var stream = File.OpenRead(encryptedTempPath);
            var metadata = new DriveFile
            {
                Name = EncryptedDriveBlobCodec.CreateOpaqueObjectName(),
                Parents = [objectFolderId]
            };
            var request = service.Files.Create(metadata, stream, "application/octet-stream");
            request.Fields = "id,name,size";
            var result = await request.UploadAsync(cancellationToken);
            if (result.Exception is not null)
            {
                throw result.Exception;
            }

            var uploadedName = request.ResponseBody?.Name;
            if (!EncryptedDriveBlobCodec.IsOpaqueObjectName(uploadedName))
            {
                throw new InvalidOperationException($"Google Drive asset upload did not produce an encrypted Audixa object name: {uploadedName ?? "(missing)"}");
            }

            var previousDriveFileId = asset.DriveFileId;
            asset.DriveFileId = request.ResponseBody?.Id
                ?? throw new InvalidOperationException("Google Drive did not return a file id.");
            if (!string.IsNullOrWhiteSpace(previousDriveFileId) &&
                !string.Equals(previousDriveFileId, asset.DriveFileId, StringComparison.Ordinal))
            {
                await TrashDriveFileAsync(service, previousDriveFileId, cancellationToken);
            }

            AppLog.Info("Google Drive Asset upload completed", new Dictionary<string, object?>
            {
                ["workId"] = work.Id,
                ["assetId"] = asset.Id,
                ["assetKind"] = asset.Kind,
                ["byteLength"] = asset.ByteLength,
                ["driveFileIdPresent"] = !string.IsNullOrWhiteSpace(asset.DriveFileId),
                ["previousDriveFileIdPresent"] = !string.IsNullOrWhiteSpace(previousDriveFileId)
            });
            return asset.DriveFileId;
        }
        catch (Exception ex)
        {
            uploadFailed = true;
            AppLog.Error("Google Drive Asset upload failed", ex, new Dictionary<string, object?>
            {
                ["workId"] = work.Id,
                ["assetId"] = asset.Id,
                ["assetKind"] = asset.Kind,
                ["assetPath"] = asset.Path,
                ["encryptedTempPath"] = encryptedTempPath
            });
            throw;
        }
        finally
        {
            if (File.Exists(encryptedTempPath))
            {
                try
                {
                    File.Delete(encryptedTempPath);
                    AppLog.Info("Google Drive encrypted temp file deleted", new Dictionary<string, object?>
                    {
                        ["encryptedTempPath"] = encryptedTempPath
                    });
                }
                catch (Exception ex)
                {
                    var context = new Dictionary<string, object?>
                    {
                        ["encryptedTempPath"] = encryptedTempPath,
                        ["workId"] = work.Id,
                        ["assetId"] = asset.Id
                    };
                    if (uploadFailed)
                    {
                        AppLog.Warn("Failed to delete Google Drive encrypted temp file after upload failure", ex, context);
                    }
                    else
                    {
                        AppLog.Error("Failed to delete Google Drive encrypted temp file after upload success", ex, context);
                        throw new IOException($"Encrypted Google Drive upload temp file could not be deleted: {encryptedTempPath}", ex);
                    }
                }
            }
        }
    }

    private static async Task<string?> GetDriveFileNameOrNullAsync(
        DriveService service,
        string fileId,
        CancellationToken cancellationToken)
    {
        try
        {
            var request = service.Files.Get(fileId);
            request.Fields = "id,name,trashed";
            var file = await request.ExecuteAsync(cancellationToken);
            if (file.Trashed == true)
            {
                return null;
            }

            return file.Name;
        }
        catch (GoogleApiException error) when (error.HttpStatusCode == System.Net.HttpStatusCode.NotFound)
        {
            return null;
        }
    }

    private static async Task TrashDriveFileAsync(DriveService service, string fileId, CancellationToken cancellationToken)
    {
        var metadata = new DriveFile
        {
            Trashed = true
        };
        var request = service.Files.Update(metadata, fileId);
        request.Fields = "id,trashed";
        await request.ExecuteAsync(cancellationToken);
    }

    public async Task<GoogleDriveAccountInfo> GetAccountInfoAsync(CancellationToken cancellationToken = default)
    {
        AppLog.Info("Google Drive account info load started");
        var service = await GetDriveServiceAsync(cancellationToken);
        var account = await GetAccountInfoAsync(service, cancellationToken);
        AppLog.Info("Google Drive account info load completed", new Dictionary<string, object?>
        {
            ["emailPresent"] = !string.IsNullOrWhiteSpace(account.EmailAddress),
            ["displayNamePresent"] = !string.IsNullOrWhiteSpace(account.DisplayName)
        });
        return account;
    }

    public async Task<string> GetOpenIdAccessTokenAsync(CancellationToken cancellationToken = default)
    {
        await GetDriveServiceAsync(cancellationToken);
        if (_credential is null)
        {
            throw new InvalidOperationException("Google認可情報を取得できませんでした。");
        }

        if (_credential.Token.IsStale)
        {
            var refreshed = await _credential.RefreshTokenAsync(cancellationToken);
            if (!refreshed)
            {
                throw new InvalidOperationException("Googleアクセストークンを更新できませんでした。再ログインしてください。");
            }
        }

        if (string.IsNullOrWhiteSpace(_credential.Token.AccessToken))
        {
            throw new InvalidOperationException("Googleアクセストークンが取得できませんでした。再ログインしてください。");
        }

        return _credential.Token.AccessToken;
    }

    public async Task<GoogleDriveAccountInfo> SelectAccountAsync(CancellationToken cancellationToken = default)
    {
        AppLog.Info("Google Drive account selection started");
        var service = await GetDriveServiceAsync(cancellationToken, forceAccountSelection: true);
        var account = await GetAccountInfoAsync(service, cancellationToken);
        AppLog.Info("Google Drive account selection completed", new Dictionary<string, object?>
        {
            ["emailPresent"] = !string.IsNullOrWhiteSpace(account.EmailAddress),
            ["displayNamePresent"] = !string.IsNullOrWhiteSpace(account.DisplayName)
        });
        return account;
    }

    public async Task<bool> IsEncryptedObjectAvailableAsync(string? driveFileId, CancellationToken cancellationToken = default)
    {
        if (string.IsNullOrWhiteSpace(driveFileId))
        {
            return false;
        }

        var service = await GetDriveServiceAsync(cancellationToken);
        var existingName = await GetDriveFileNameOrNullAsync(service, driveFileId.Trim(), cancellationToken);
        return EncryptedDriveBlobCodec.IsOpaqueObjectName(existingName);
    }

    public async Task<int> CleanupLegacyPlaintextLayoutAsync(
        IProgress<string>? progress = null,
        CancellationToken cancellationToken = default)
    {
        AppLog.Info("Google Drive legacy plaintext cleanup started");
        var service = await GetDriveServiceAsync(cancellationToken);
        var rootFolderId = await GetRootFolderIdAsync(service, cancellationToken);
        var trashedCount = 0;
        string? pageToken = null;
        do
        {
            var list = service.Files.List();
            list.Q = $"'{EscapeDriveQuery(rootFolderId)}' in parents and trashed = false";
            list.Fields = "nextPageToken,files(id,name,mimeType)";
            list.PageSize = 100;
            list.PageToken = pageToken;
            var page = await list.ExecuteAsync(cancellationToken);
            foreach (var file in page.Files ?? [])
            {
                if (string.IsNullOrWhiteSpace(file.Id) ||
                    string.Equals(file.Name, DriveFormatVersionFolderName, StringComparison.Ordinal))
                {
                    continue;
                }

                progress?.Report($"旧Drive配置をゴミ箱へ移動中: {file.Name}");
                await TrashDriveFileAsync(service, file.Id, cancellationToken);
                trashedCount++;
            }

            pageToken = page.NextPageToken;
        }
        while (!string.IsNullOrWhiteSpace(pageToken));

        AppLog.Info("Google Drive legacy plaintext cleanup completed", new Dictionary<string, object?>
        {
            ["trashedCount"] = trashedCount
        });
        return trashedCount;
    }

    private static async Task<GoogleDriveAccountInfo> GetAccountInfoAsync(DriveService service, CancellationToken cancellationToken)
    {
        var request = service.About.Get();
        request.Fields = "user(displayName,emailAddress)";
        var about = await request.ExecuteAsync(cancellationToken);
        var user = about.User;
        var openIdUser = await GetOpenIdUserInfoAsync(service, cancellationToken);
        var email = !string.IsNullOrWhiteSpace(openIdUser?.Email)
            ? openIdUser.Email.Trim()
            : string.IsNullOrWhiteSpace(user?.EmailAddress)
            ? "Googleアカウント"
            : user.EmailAddress.Trim();
        var name = !string.IsNullOrWhiteSpace(openIdUser?.Name)
            ? openIdUser.Name.Trim()
            : string.IsNullOrWhiteSpace(user?.DisplayName)
            ? email
            : user.DisplayName.Trim();
        return new GoogleDriveAccountInfo(name, email, string.IsNullOrWhiteSpace(openIdUser?.Subject) ? null : openIdUser.Subject.Trim());
    }

    private static async Task<GoogleOpenIdUserInfo?> GetOpenIdUserInfoAsync(DriveService service, CancellationToken cancellationToken)
    {
        using var response = await service.HttpClient.GetAsync("https://openidconnect.googleapis.com/v1/userinfo", cancellationToken);
        if (!response.IsSuccessStatusCode)
        {
            AppLog.Warn("Google OpenID userinfo load failed", new Dictionary<string, object?>
            {
                ["statusCode"] = (int)response.StatusCode
            });
            return null;
        }

        await using var stream = await response.Content.ReadAsStreamAsync(cancellationToken);
        return await JsonSerializer.DeserializeAsync<GoogleOpenIdUserInfo>(stream, cancellationToken: cancellationToken);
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

        await _serviceSemaphore.WaitAsync(cancellationToken);
        try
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
            if (!forceAccountSelection && SavedAccountRequiresOpenIdConsent(tokenStorePath))
            {
                AppLog.Info("Google saved account requires OpenID consent; clearing token store", new Dictionary<string, object?>
                {
                    ["tokenStorePath"] = tokenStorePath
                });
                ClearSavedAccount();
                _driveService = null;
            }

            AppLog.Info("Google Drive service authorization started", new Dictionary<string, object?>
            {
                ["tokenStorePath"] = tokenStorePath,
                ["forceAccountSelection"] = forceAccountSelection,
                ["rootFolderName"] = _options.GoogleDriveRootFolderName
            });
            var initializer = new GoogleAuthorizationCodeFlow.Initializer
            {
                ClientSecrets = secrets,
                Prompt = forceAccountSelection ? "select_account" : null
            };
            var credential = await GoogleWebAuthorizationBroker.AuthorizeAsync(
                initializer,
                GoogleOauthScopes,
                "audixa-desktop",
                usePkce: true,
                taskCancellationToken: cancellationToken,
                dataStore: new FileDataStore(tokenStorePath, fullPath: true),
                codeReceiver: new WinUiLocalServerCodeReceiver());
            _credential = credential;

            _driveService = new DriveService(new BaseClientService.Initializer
            {
                HttpClientInitializer = credential,
                ApplicationName = "Audixa"
            });
            AppLog.Info("Google Drive service authorization completed", new Dictionary<string, object?>
            {
                ["tokenStorePath"] = tokenStorePath,
                ["forceAccountSelection"] = forceAccountSelection
            });
            return _driveService;
        }
        finally
        {
            _serviceSemaphore.Release();
        }
    }

    private static bool SavedAccountRequiresOpenIdConsent(string tokenStorePath)
    {
        if (!Directory.Exists(tokenStorePath))
        {
            return false;
        }

        foreach (var filePath in Directory.EnumerateFiles(tokenStorePath, "*", SearchOption.AllDirectories))
        {
            try
            {
                using var document = JsonDocument.Parse(File.ReadAllText(filePath));
                if (!document.RootElement.TryGetProperty("scope", out var scopeElement) ||
                    scopeElement.ValueKind != JsonValueKind.String)
                {
                    return true;
                }

                var grantedScopes = scopeElement.GetString()
                    ?.Split(' ', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries)
                    .ToHashSet(StringComparer.OrdinalIgnoreCase) ?? [];
                if (RequiredSavedConsentScopes.Any(scope => !grantedScopes.Contains(scope)))
                {
                    return true;
                }
            }
            catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or JsonException)
            {
                AppLog.Warn("Google saved account scope inspection failed", ex, new Dictionary<string, object?>
                {
                    ["tokenStorePath"] = tokenStorePath
                });
                return true;
            }
        }

        return false;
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
        await _metadataSemaphore.WaitAsync(cancellationToken);
        try
        {
            return await GetRootFolderIdCoreAsync(service, cancellationToken);
        }
        finally
        {
            _metadataSemaphore.Release();
        }
    }

    private async Task<string> GetRootFolderIdCoreAsync(DriveService service, CancellationToken cancellationToken)
    {
        if (!string.IsNullOrWhiteSpace(_rootFolderId))
        {
            return _rootFolderId;
        }

        _rootFolderId = await FindOrCreateFolderAsync(service, "root", _options.GoogleDriveRootFolderName, cancellationToken);
        return _rootFolderId;
    }

    private async Task<string> GetVersionFolderIdAsync(DriveService service, CancellationToken cancellationToken)
    {
        await _metadataSemaphore.WaitAsync(cancellationToken);
        try
        {
            return await GetVersionFolderIdCoreAsync(service, cancellationToken);
        }
        finally
        {
            _metadataSemaphore.Release();
        }
    }

    private async Task<string> GetVersionFolderIdCoreAsync(DriveService service, CancellationToken cancellationToken)
    {
        if (!string.IsNullOrWhiteSpace(_versionFolderId))
        {
            return _versionFolderId;
        }

        var rootFolderId = await GetRootFolderIdCoreAsync(service, cancellationToken);
        _versionFolderId = await FindOrCreateFolderAsync(service, rootFolderId, DriveFormatVersionFolderName, cancellationToken);
        return _versionFolderId;
    }

    private async Task<byte[]> GetDriveKeyAsync(DriveService service, CancellationToken cancellationToken)
    {
        await _metadataSemaphore.WaitAsync(cancellationToken);
        try
        {
            return await GetDriveKeyCoreAsync(service, cancellationToken);
        }
        finally
        {
            _metadataSemaphore.Release();
        }
    }

    private async Task<byte[]> GetDriveKeyCoreAsync(DriveService service, CancellationToken cancellationToken)
    {
        if (_driveKey is not null)
        {
            return _driveKey;
        }

        var versionFolderId = await GetVersionFolderIdCoreAsync(service, cancellationToken);
        var existingKeyFileId = await FindFileAsync(service, versionFolderId, DriveKeyFileName, cancellationToken);
        if (!string.IsNullOrWhiteSpace(existingKeyFileId))
        {
            AppLog.Info("Google Drive encryption key found", new Dictionary<string, object?>
            {
                ["keyFileIdPresent"] = true
            });
            return await ReadDriveKeyAsync(service, existingKeyFileId, cancellationToken);
        }

        _driveKey = EncryptedDriveBlobCodec.CreateKey();
        AppLog.Info("Google Drive encryption key creation started");
        using var stream = new MemoryStream(_driveKey, writable: false);
        var metadata = new DriveFile
        {
            Name = DriveKeyFileName,
            Parents = [versionFolderId]
        };
        var request = service.Files.Create(metadata, stream, "application/octet-stream");
        request.Fields = "id,name,size";
        var result = await request.UploadAsync(cancellationToken);
        if (result.Exception is not null)
        {
            throw result.Exception;
        }

        AppLog.Info("Google Drive encryption key creation completed", new Dictionary<string, object?>
        {
            ["keyFileIdPresent"] = !string.IsNullOrWhiteSpace(request.ResponseBody?.Id)
        });
        return _driveKey;
    }

    private async Task<byte[]> GetExistingDriveKeyAsync(DriveService service, CancellationToken cancellationToken)
    {
        await _metadataSemaphore.WaitAsync(cancellationToken);
        try
        {
            return await GetExistingDriveKeyCoreAsync(service, cancellationToken);
        }
        finally
        {
            _metadataSemaphore.Release();
        }
    }

    private async Task<byte[]> GetExistingDriveKeyCoreAsync(DriveService service, CancellationToken cancellationToken)
    {
        if (_driveKey is not null)
        {
            return _driveKey;
        }

        var versionFolderId = await GetVersionFolderIdCoreAsync(service, cancellationToken);
        var existingKeyFileId = await FindFileAsync(service, versionFolderId, DriveKeyFileName, cancellationToken);
        if (string.IsNullOrWhiteSpace(existingKeyFileId))
        {
            AppLog.Error("Google Drive encryption key missing", null, new Dictionary<string, object?>
            {
                ["rootFolderName"] = _options.GoogleDriveRootFolderName,
                ["versionFolderName"] = DriveFormatVersionFolderName
            });
            throw new InvalidOperationException($"Audixa Drive key was not found: {_options.GoogleDriveRootFolderName}/{DriveFormatVersionFolderName}/{DriveKeyFileName}");
        }

        return await ReadDriveKeyAsync(service, existingKeyFileId, cancellationToken);
    }

    private async Task<byte[]> ReadDriveKeyAsync(DriveService service, string fileId, CancellationToken cancellationToken)
    {
        AppLog.Info("Google Drive encryption key read started", new Dictionary<string, object?>
        {
            ["keyFileIdPresent"] = !string.IsNullOrWhiteSpace(fileId)
        });
        using var output = new MemoryStream();
        var download = service.Files.Get(fileId);
        await download.DownloadAsync(output, cancellationToken);
        _driveKey = output.ToArray();
        EncryptedDriveBlobCodec.ValidateKey(_driveKey);
        AppLog.Info("Google Drive encryption key read completed", new Dictionary<string, object?>
        {
            ["keyByteLength"] = _driveKey.Length
        });
        return _driveKey;
    }

    private async Task<string> GetObjectFolderIdAsync(DriveService service, string assetId, CancellationToken cancellationToken)
    {
        await _metadataSemaphore.WaitAsync(cancellationToken);
        try
        {
            return await GetObjectFolderIdCoreAsync(service, assetId, cancellationToken);
        }
        finally
        {
            _metadataSemaphore.Release();
        }
    }

    private async Task<string> GetObjectFolderIdCoreAsync(DriveService service, string assetId, CancellationToken cancellationToken)
    {
        var versionFolderId = await GetVersionFolderIdCoreAsync(service, cancellationToken);
        var objectsFolderId = await FindOrCreateFolderAsync(service, versionFolderId, DriveObjectsFolderName, cancellationToken);
        var shard = ComputeObjectShard(assetId);
        var firstShardFolderId = await FindOrCreateFolderAsync(service, objectsFolderId, shard[..2], cancellationToken);
        return await FindOrCreateFolderAsync(service, firstShardFolderId, shard.Substring(2, 2), cancellationToken);
    }

    private static string ComputeObjectShard(string assetId)
    {
        var hash = SHA256.HashData(Encoding.UTF8.GetBytes(assetId));
        return Convert.ToHexString(hash).ToLowerInvariant();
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
            AppLog.Info("Google Drive folder found", new Dictionary<string, object?>
            {
                ["folderName"] = folderName,
                ["parentIdPresent"] = !string.IsNullOrWhiteSpace(parentId)
            });
            return folder.Id;
        }

        AppLog.Info("Google Drive folder creation started", new Dictionary<string, object?>
        {
            ["folderName"] = folderName,
            ["parentIdPresent"] = !string.IsNullOrWhiteSpace(parentId)
        });
        var create = service.Files.Create(new DriveFile
        {
            Name = folderName,
            MimeType = "application/vnd.google-apps.folder",
            Parents = [parentId]
        });
        create.Fields = "id";
        var created = await create.ExecuteAsync(cancellationToken);
        AppLog.Info("Google Drive folder creation completed", new Dictionary<string, object?>
        {
            ["folderName"] = folderName,
            ["folderIdPresent"] = !string.IsNullOrWhiteSpace(created.Id)
        });
        return created.Id;
    }

    private static async Task<string?> FindFileAsync(
        DriveService service,
        string parentId,
        string fileName,
        CancellationToken cancellationToken)
    {
        var list = service.Files.List();
        list.Q = $"mimeType != 'application/vnd.google-apps.folder' and name = '{EscapeDriveQuery(fileName)}' and '{EscapeDriveQuery(parentId)}' in parents and trashed = false";
        list.Fields = "files(id,name)";
        list.PageSize = 1;
        var existing = await list.ExecuteAsync(cancellationToken);
        return existing.Files?.FirstOrDefault()?.Id;
    }

    private static string EscapeDriveQuery(string value)
    {
        return value.Replace("\\", "\\\\", StringComparison.Ordinal).Replace("'", "\\'", StringComparison.Ordinal);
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
            catch (Exception ex)
            {
                AppLog.Warn("Google OAuth browser launch via WinUI failed", ex);
            }

            try
            {
                if (base.OpenBrowser(url))
                {
                    return true;
                }
            }
            catch (Exception ex)
            {
                AppLog.Warn("Google OAuth browser launch via default receiver failed", ex);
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
