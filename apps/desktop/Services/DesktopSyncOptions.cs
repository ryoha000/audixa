using System.Text.Json;

namespace Audixa.Desktop.Services;

public sealed class DesktopSyncOptions
{
    private static readonly JsonSerializerOptions SerializerOptions = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase,
        WriteIndented = true
    };

    public string ApiBaseUrl { get; set; } = "https://audixa-api.the7uya.workers.dev";
    public string GoogleClientId { get; set; } = "";
    public string GoogleClientSecret { get; set; } = "";
    public string GoogleProjectId { get; set; } = "";
    public string GoogleDriveRootFolderName { get; set; } = "Audixa";

    public static string SettingsPath => Path.Combine(
        AudixaPaths.DataRoot,
        "sync-settings.json");

    public static async Task<DesktopSyncOptions> LoadAsync(CancellationToken cancellationToken = default)
    {
        AppLog.Info("Desktop sync settings load started", new Dictionary<string, object?>
        {
            ["settingsPath"] = SettingsPath
        });

        if (!File.Exists(SettingsPath))
        {
            AppLog.Warn("Desktop sync settings load failed", new Dictionary<string, object?>
            {
                ["settingsPath"] = SettingsPath,
                ["reason"] = "missing_file"
            });
            throw new InvalidOperationException($"同期設定ファイルが見つかりません: {SettingsPath}");
        }

        try
        {
            await using var stream = File.OpenRead(SettingsPath);
            var options = await JsonSerializer.DeserializeAsync<DesktopSyncOptions>(stream, SerializerOptions, cancellationToken)
                ?? new DesktopSyncOptions();
            var missingFields = new List<string>();
            if (string.IsNullOrWhiteSpace(options.GoogleClientId))
            {
                missingFields.Add(nameof(GoogleClientId));
            }

            if (string.IsNullOrWhiteSpace(options.GoogleClientSecret))
            {
                missingFields.Add(nameof(GoogleClientSecret));
            }

            if (missingFields.Count > 0)
            {
                AppLog.Warn("Desktop sync settings missing required fields", new Dictionary<string, object?>
                {
                    ["settingsPath"] = SettingsPath,
                    ["missingFields"] = string.Join("|", missingFields),
                    ["apiBaseUrlSet"] = !string.IsNullOrWhiteSpace(options.ApiBaseUrl),
                    ["googleClientIdSet"] = !string.IsNullOrWhiteSpace(options.GoogleClientId),
                    ["googleClientSecretSet"] = !string.IsNullOrWhiteSpace(options.GoogleClientSecret),
                    ["googleProjectIdSet"] = !string.IsNullOrWhiteSpace(options.GoogleProjectId),
                    ["googleDriveRootFolderNameSet"] = !string.IsNullOrWhiteSpace(options.GoogleDriveRootFolderName)
                });
                throw new InvalidOperationException($"Google Drive OAuthクライアント設定が不足しています: {SettingsPath}");
            }

            AppLog.Info("Desktop sync settings load completed", new Dictionary<string, object?>
            {
                ["settingsPath"] = SettingsPath,
                ["apiBaseUrl"] = options.ApiBaseUrl,
                ["googleClientIdSet"] = true,
                ["googleClientSecretSet"] = true,
                ["googleProjectIdSet"] = !string.IsNullOrWhiteSpace(options.GoogleProjectId),
                ["googleDriveRootFolderName"] = options.GoogleDriveRootFolderName
            });

            return options;
        }
        catch (Exception ex) when (ex is not InvalidOperationException)
        {
            AppLog.Error("Desktop sync settings load failed", ex, new Dictionary<string, object?>
            {
                ["settingsPath"] = SettingsPath
            });
            throw;
        }
    }
}
