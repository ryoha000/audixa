namespace Audixa.Desktop.Services;

public static class AudixaPaths
{
    public static string DataRoot { get; } = ResolveDataRoot();

    private static string ResolveDataRoot()
    {
        var configuredPath =
            Environment.GetEnvironmentVariable("AUDIXA_DATA_ROOT") ??
            Environment.GetEnvironmentVariable("AUDIXA_DATA_ROOT", EnvironmentVariableTarget.User) ??
            Environment.GetEnvironmentVariable("AUDIXA_DATA_ROOT", EnvironmentVariableTarget.Machine);
        if (!string.IsNullOrWhiteSpace(configuredPath))
        {
            return Path.GetFullPath(Environment.ExpandEnvironmentVariables(configuredPath.Trim()));
        }

        return Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            "Audixa");
    }
}
