using Windows.Foundation;
using Windows.Media.Core;
using Windows.Media.Playback;
using Windows.Storage;

namespace Audixa.Desktop.Services;

public static class AudioDurationReader
{
    private static readonly TimeSpan MediaProbeTimeout = TimeSpan.FromSeconds(5);

    public static async Task<int> ReadDurationSecondsAsync(string path, CancellationToken cancellationToken = default)
    {
        if (string.IsNullOrWhiteSpace(path) || !File.Exists(path))
        {
            return 0;
        }

        var propertyDuration = await TryReadFilePropertyDurationSecondsAsync(path);
        if (propertyDuration > 0)
        {
            return propertyDuration;
        }

        return await TryReadMediaPlayerDurationSecondsAsync(path, cancellationToken);
    }

    private static async Task<int> TryReadFilePropertyDurationSecondsAsync(string path)
    {
        try
        {
            var file = await StorageFile.GetFileFromPathAsync(path);
            var properties = await file.Properties.GetMusicPropertiesAsync();
            return ToDurationSeconds(properties.Duration);
        }
        catch
        {
            return 0;
        }
    }

    private static async Task<int> TryReadMediaPlayerDurationSecondsAsync(string path, CancellationToken cancellationToken)
    {
        var completion = new TaskCompletionSource<TimeSpan>(TaskCreationOptions.RunContinuationsAsynchronously);
        using var player = new MediaPlayer();

        TypedEventHandler<MediaPlayer, object>? openedHandler = null;
        TypedEventHandler<MediaPlayer, MediaPlayerFailedEventArgs>? failedHandler = null;
        openedHandler = (sender, _) => completion.TrySetResult(sender.PlaybackSession.NaturalDuration);
        failedHandler = (_, _) => completion.TrySetResult(TimeSpan.Zero);

        player.MediaOpened += openedHandler;
        player.MediaFailed += failedHandler;

        try
        {
            using var cancellationRegistration = cancellationToken.Register(
                () => completion.TrySetCanceled(cancellationToken));
            var timeoutTask = Task.Delay(MediaProbeTimeout, cancellationToken);

            player.Source = MediaSource.CreateFromUri(new Uri(path));
            var completedTask = await Task.WhenAny(completion.Task, timeoutTask);
            if (completedTask != completion.Task)
            {
                return 0;
            }

            return ToDurationSeconds(await completion.Task);
        }
        catch
        {
            return 0;
        }
        finally
        {
            player.MediaOpened -= openedHandler;
            player.MediaFailed -= failedHandler;
            player.Source = null;
        }
    }

    private static int ToDurationSeconds(TimeSpan duration)
    {
        return duration > TimeSpan.Zero
            ? Math.Max(1, (int)Math.Round(duration.TotalSeconds))
            : 0;
    }
}
