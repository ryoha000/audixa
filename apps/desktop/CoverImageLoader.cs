using Audixa.Desktop.Services;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media.Imaging;

namespace Audixa.Desktop;

// The page owns one loader. Only this UI thread touches Image controls, pending
// subscriptions and decoded sources. Disk access and resizing run in the cache.
internal sealed class CoverImageLoader
{
    private const long MemoryBudget = 48L * 1024 * 1024;
    private readonly CoverThumbnailCache _thumbnails = new();
    private readonly Dictionary<Request, PendingLoad> _pending = [];
    private readonly Dictionary<Request, long> _retryAfter = [];
    private readonly Dictionary<Request, LinkedListNode<DecodedCover>> _decoded = [];
    private readonly LinkedList<DecodedCover> _recent = [];
    private long _bytes;

    public void Show(Image image, string? path, FrameworkElement? fallback = null, bool detail = false)
    {
        if (string.IsNullOrWhiteSpace(path))
        {
            Release(image);
            if (fallback is not null)
            {
                fallback.Visibility = Visibility.Visible;
            }
            return;
        }

        var scale = image.XamlRoot?.RasterizationScale ?? 1;
        var tilePixels = Math.Clamp((int)Math.Ceiling(148 * scale / 32) * 32, 160, 384);
        var pixels = detail ? Math.Clamp((int)Math.Ceiling(344 * scale), 344, 1024) : tilePixels;
        var request = new Request(path, pixels, detail);
        if (image.Tag is Request current && current == request &&
            (image.Source is not null || _pending.ContainsKey(request)))
        {
            return;
        }

        Release(image);
        image.Tag = request;
        if (fallback is not null)
        {
            fallback.Visibility = Visibility.Collapsed;
        }

        if (Find(request) is { } cached)
        {
            image.Source = cached;
            return;
        }

        if (detail)
        {
            image.Source = Find(new Request(path, tilePixels, false));
        }

        // A failed image can be rebound many times as GridView relays out.
        // Keep the placeholder steady instead of retrying every scroll frame.
        if (_retryAfter.TryGetValue(request, out var retryAfter))
        {
            if (Environment.TickCount64 < retryAfter)
            {
                if (fallback is not null && image.Source is null)
                {
                    fallback.Visibility = Visibility.Visible;
                }
                return;
            }

            _retryAfter.Remove(request);
        }

        if (_pending.TryGetValue(request, out var pending))
        {
            pending.Targets[image] = fallback;
            return;
        }

        pending = new PendingLoad();
        pending.Targets.Add(image, fallback);
        _pending.Add(request, pending);
        _ = LoadAsync(request, pending);
    }

    public void Release(Image image)
    {
        if (image.Tag is Request request && _pending.TryGetValue(request, out var pending))
        {
            pending.Targets.Remove(image);
            if (pending.Targets.Count == 0)
            {
                _pending.Remove(request);
                pending.Cancellation.Cancel();
            }
        }

        image.Tag = null;
        image.Source = null;
    }

    public void Invalidate(string? path)
    {
        if (string.IsNullOrWhiteSpace(path))
        {
            return;
        }

        bool MatchesPath(Request request) => string.Equals(request.Path, path, StringComparison.OrdinalIgnoreCase);
        foreach (var key in _decoded.Keys.Where(MatchesPath).ToArray())
        {
            Remove(_decoded[key]);
        }

        foreach (var key in _retryAfter.Keys.Where(MatchesPath).ToArray())
        {
            _retryAfter.Remove(key);
        }

        foreach (var key in _pending.Keys.Where(MatchesPath).ToArray())
        {
            var pending = _pending[key];
            _pending.Remove(key);
            pending.Cancellation.Cancel();
            foreach (var (image, fallback) in pending.Targets)
            {
                image.Tag = null;
                Show(image, key.Path, fallback, key.Detail);
            }
        }
    }

    private async Task LoadAsync(Request request, PendingLoad pending)
    {
        var token = pending.Cancellation.Token;
        try
        {
            using var bitmap = await _thumbnails.ReadAsync(request.Path, request.Pixels, !request.Detail, token);
            token.ThrowIfCancellationRequested();
            // The cached source can be reattached well after the decoder frame
            // closes. Give XAML its own pixels for recycling and device loss.
            var source = new WriteableBitmap(bitmap.PixelWidth, bitmap.PixelHeight);
            bitmap.CopyToBuffer(source.PixelBuffer);
            source.Invalidate();
            var bytes = (long)bitmap.PixelWidth * bitmap.PixelHeight * 4;
            _decoded.Add(request, _recent.AddFirst(new DecodedCover(request, source, bytes)));
            _bytes += bytes;
            while (_bytes > MemoryBudget || _decoded.Count > 256)
            {
                Remove(_recent.Last!);
            }

            foreach (var image in pending.Targets.Keys)
            {
                image.Source = source;
            }
        }
        catch (Exception) when (token.IsCancellationRequested)
        {
            // All consumers scrolled away or were rebound while the image was loading.
        }
        catch (Exception ex)
        {
            if (_retryAfter.Count >= 256)
            {
                _retryAfter.Clear();
            }
            _retryAfter[request] = Environment.TickCount64 + 30_000;
            AppLog.Warn("Cover image unavailable", ex, new Dictionary<string, object?> { ["path"] = request.Path });
            foreach (var (image, fallback) in pending.Targets)
            {
                if (fallback is not null && image.Source is null)
                {
                    fallback.Visibility = Visibility.Visible;
                }
            }
        }
        finally
        {
            if (_pending.GetValueOrDefault(request) == pending)
            {
                _pending.Remove(request);
            }

            pending.Cancellation.Dispose();
        }
    }

    private WriteableBitmap? Find(Request request)
    {
        if (!_decoded.TryGetValue(request, out var node))
        {
            return null;
        }

        _recent.Remove(node);
        _recent.AddFirst(node);
        return node.Value.Source;
    }

    private void Remove(LinkedListNode<DecodedCover> node)
    {
        _decoded.Remove(node.Value.Request);
        _recent.Remove(node);
        _bytes -= node.Value.Bytes;
    }

    private sealed record Request(string Path, int Pixels, bool Detail);
    private sealed record DecodedCover(Request Request, WriteableBitmap Source, long Bytes);
    private sealed class PendingLoad
    {
        public Dictionary<Image, FrameworkElement?> Targets { get; } = [];
        public CancellationTokenSource Cancellation { get; } = new();
    }
}
