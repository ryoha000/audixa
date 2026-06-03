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
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
        "Audixa",
        "sync-settings.json");

    public static async Task<DesktopSyncOptions> LoadAsync(CancellationToken cancellationToken = default)
    {
        if (!File.Exists(SettingsPath))
        {
            throw new InvalidOperationException($"Sync settings are missing: {SettingsPath}");
        }

        await using var stream = File.OpenRead(SettingsPath);
        var options = await JsonSerializer.DeserializeAsync<DesktopSyncOptions>(stream, SerializerOptions, cancellationToken)
            ?? new DesktopSyncOptions();
        if (string.IsNullOrWhiteSpace(options.GoogleClientId) || string.IsNullOrWhiteSpace(options.GoogleClientSecret))
        {
            throw new InvalidOperationException("Google Drive OAuth client settings are incomplete.");
        }

        return options;
    }
}
