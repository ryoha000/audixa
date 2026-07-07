using System.Diagnostics;
using System.Runtime.CompilerServices;
using System.Text;

namespace Audixa.Desktop.Services;

public enum AppLogLevel
{
    Debug,
    Info,
    Warn,
    Error,
    Fatal
}

public static class AppLog
{
    private static readonly object Gate = new();
    private static readonly TimeSpan Retention = TimeSpan.FromDays(14);
    private static readonly string[] SensitiveKeyFragments =
    [
        "authorization",
        "bearer",
        "clientsecret",
        "client_secret",
        "credential",
        "devicetoken",
        "device_token",
        "drivetoken",
        "key",
        "oauth",
        "password",
        "secret",
        "token"
    ];
    private static bool _initialized;

    public static string LogDirectory => Path.Combine(AudixaPaths.DataRoot, "logs");

    public static string CurrentLogPath => Path.Combine(
        LogDirectory,
        $"audixa-desktop-{DateTimeOffset.Now:yyyyMMdd}.log");

    public static void Initialize()
    {
        if (_initialized)
        {
            return;
        }

        lock (Gate)
        {
            if (_initialized)
            {
                return;
            }

            Directory.CreateDirectory(LogDirectory);
            DeleteExpiredLogs();
            _initialized = true;
        }

        Info("Log initialized", new Dictionary<string, object?>
        {
            ["logPath"] = CurrentLogPath,
            ["dataRoot"] = AudixaPaths.DataRoot,
            ["processId"] = Environment.ProcessId,
            ["processPath"] = Environment.ProcessPath,
            ["version"] = typeof(AppLog).Assembly.GetName().Version?.ToString(),
            ["osVersion"] = Environment.OSVersion.VersionString,
            ["runtime"] = Environment.Version.ToString(),
            ["machine"] = Environment.MachineName,
            ["user"] = Environment.UserName
        });
    }

    public static void Debug(string message, IReadOnlyDictionary<string, object?>? context = null, [CallerMemberName] string member = "") =>
        Write(AppLogLevel.Debug, message, null, context, member);

    public static void Info(string message, IReadOnlyDictionary<string, object?>? context = null, [CallerMemberName] string member = "") =>
        Write(AppLogLevel.Info, message, null, context, member);

    public static void Warn(string message, IReadOnlyDictionary<string, object?>? context = null, [CallerMemberName] string member = "") =>
        Write(AppLogLevel.Warn, message, null, context, member);

    public static void Warn(string message, Exception? exception, IReadOnlyDictionary<string, object?>? context = null, [CallerMemberName] string member = "") =>
        Write(AppLogLevel.Warn, message, exception, context, member);

    public static void Error(string message, Exception? exception = null, IReadOnlyDictionary<string, object?>? context = null, [CallerMemberName] string member = "") =>
        Write(AppLogLevel.Error, message, exception, context, member);

    public static void Fatal(string message, Exception? exception = null, IReadOnlyDictionary<string, object?>? context = null, [CallerMemberName] string member = "") =>
        Write(AppLogLevel.Fatal, message, exception, context, member);

    public static IDisposable Operation(string name, IReadOnlyDictionary<string, object?>? context = null, [CallerMemberName] string member = "")
    {
        Info($"{name} started", context, member);
        return new OperationScope(name, context, member);
    }

    public static async Task OperationAsync(
        string name,
        Func<Task> operation,
        IReadOnlyDictionary<string, object?>? context = null,
        [CallerMemberName] string member = "")
    {
        Info($"{name} started", context, member);
        var stopwatch = Stopwatch.StartNew();
        try
        {
            await operation();
            stopwatch.Stop();
            Info($"{name} completed", WithElapsed(context, stopwatch.ElapsedMilliseconds), member);
        }
        catch (Exception ex)
        {
            stopwatch.Stop();
            Error($"{name} failed", ex, WithElapsed(context, stopwatch.ElapsedMilliseconds), member);
            throw;
        }
    }

    public static async Task<T> OperationAsync<T>(
        string name,
        Func<Task<T>> operation,
        IReadOnlyDictionary<string, object?>? context = null,
        [CallerMemberName] string member = "")
    {
        Info($"{name} started", context, member);
        var stopwatch = Stopwatch.StartNew();
        try
        {
            var result = await operation();
            stopwatch.Stop();
            Info($"{name} completed", WithElapsed(context, stopwatch.ElapsedMilliseconds), member);
            return result;
        }
        catch (Exception ex)
        {
            stopwatch.Stop();
            Error($"{name} failed", ex, WithElapsed(context, stopwatch.ElapsedMilliseconds), member);
            throw;
        }
    }

    private static IReadOnlyDictionary<string, object?> WithElapsed(
        IReadOnlyDictionary<string, object?>? context,
        long elapsedMilliseconds)
    {
        var result = context is null
            ? new Dictionary<string, object?>()
            : new Dictionary<string, object?>(context);
        result["elapsedMs"] = elapsedMilliseconds;
        return result;
    }

    private static void Write(
        AppLogLevel level,
        string message,
        Exception? exception,
        IReadOnlyDictionary<string, object?>? context,
        string member)
    {
        try
        {
            EnsureInitialized();
            var line = FormatLine(level, message, exception, context, member);
            lock (Gate)
            {
                File.AppendAllText(CurrentLogPath, line, Encoding.UTF8);
            }

            System.Diagnostics.Debug.Write(line);
        }
        catch
        {
            // Logging must never be the reason the app fails.
        }
    }

    private static void EnsureInitialized()
    {
        if (_initialized)
        {
            return;
        }

        lock (Gate)
        {
            if (_initialized)
            {
                return;
            }

            Directory.CreateDirectory(LogDirectory);
            _initialized = true;
        }
    }

    private static string FormatLine(
        AppLogLevel level,
        string message,
        Exception? exception,
        IReadOnlyDictionary<string, object?>? context,
        string member)
    {
        var builder = new StringBuilder();
        builder.Append(DateTimeOffset.Now.ToString("O"));
        builder.Append(" [").Append(level).Append(']');
        builder.Append(" [").Append(Environment.CurrentManagedThreadId).Append(']');
        if (!string.IsNullOrWhiteSpace(member))
        {
            builder.Append(" [").Append(member).Append(']');
        }

        builder.Append(' ').Append(message);

        if (context is not null && context.Count > 0)
        {
            builder.Append(" | ");
            builder.AppendJoin(
                ", ",
                context.Select(item => $"{item.Key}={FormatValue(item.Key, item.Value)}"));
        }

        if (exception is not null)
        {
            builder.AppendLine();
            builder.Append(RedactText(exception.ToString()));
        }

        builder.AppendLine();
        return builder.ToString();
    }

    private static string FormatValue(string key, object? value)
    {
        if (value is null)
        {
            return "(null)";
        }

        if (IsSensitiveKey(key))
        {
            return "[redacted]";
        }

        var text = value switch
        {
            string stringValue => stringValue,
            DateTimeOffset dateTimeOffset => dateTimeOffset.ToString("O"),
            DateTime dateTime => dateTime.ToString("O"),
            _ => Convert.ToString(value, System.Globalization.CultureInfo.InvariantCulture) ?? ""
        };

        return RedactText(text)
            .Replace("\r", "\\r", StringComparison.Ordinal)
            .Replace("\n", "\\n", StringComparison.Ordinal);
    }

    private static bool IsSensitiveKey(string key)
    {
        var normalized = key
            .Replace("-", "", StringComparison.Ordinal)
            .Replace("_", "", StringComparison.Ordinal)
            .ToLowerInvariant();
        return SensitiveKeyFragments.Any(fragment => normalized.Contains(
            fragment.Replace("_", "", StringComparison.Ordinal),
            StringComparison.Ordinal));
    }

    private static string RedactText(string text)
    {
        var redacted = text;
        redacted = System.Text.RegularExpressions.Regex.Replace(
            redacted,
            @"(?i)(authorization\s*[:=]\s*bearer\s+)[^\s,;]+",
            "$1[redacted]");
        redacted = System.Text.RegularExpressions.Regex.Replace(
            redacted,
            @"(?i)((?:access|refresh|device|id)?_?token\s*[:=]\s*)[^\s,;]+",
            "$1[redacted]");
        redacted = System.Text.RegularExpressions.Regex.Replace(
            redacted,
            @"(?i)((?:client_?secret|secret|password|code)\s*[:=]\s*)[^\s,;]+",
            "$1[redacted]");
        redacted = System.Text.RegularExpressions.Regex.Replace(
            redacted,
            @"(?i)([?&](?:code|token|access_token|refresh_token|id_token|client_secret)=)[^&\s]+",
            "$1[redacted]");
        return redacted;
    }

    private static void DeleteExpiredLogs()
    {
        var cutoff = DateTimeOffset.Now - Retention;
        foreach (var file in Directory.EnumerateFiles(LogDirectory, "audixa-desktop-*.log"))
        {
            try
            {
                if (File.GetLastWriteTimeUtc(file) < cutoff.UtcDateTime)
                {
                    File.Delete(file);
                }
            }
            catch (Exception ex)
            {
                System.Diagnostics.Debug.WriteLine($"Failed to delete expired log file: {file}: {ex}");
            }
        }
    }

    private sealed class OperationScope(
        string name,
        IReadOnlyDictionary<string, object?>? context,
        string member) : IDisposable
    {
        private readonly Stopwatch _stopwatch = Stopwatch.StartNew();
        private bool _disposed;

        public void Dispose()
        {
            if (_disposed)
            {
                return;
            }

            _disposed = true;
            _stopwatch.Stop();
            var completedContext = context is null
                ? new Dictionary<string, object?>()
                : new Dictionary<string, object?>(context);
            completedContext["elapsedMs"] = _stopwatch.ElapsedMilliseconds;
            completedContext["status"] = "unknown";
            Info($"{name} scope ended", completedContext, member);
        }
    }
}
