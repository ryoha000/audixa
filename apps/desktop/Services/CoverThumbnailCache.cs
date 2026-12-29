using System.Security.Cryptography;
using System.Text;
using Windows.Graphics.Imaging;
using Windows.Storage;

namespace Audixa.Desktop.Services;

// This cache is local to the Windows user. Only the original files in the library
// are Assets. A missing or damaged preview is always safe to regenerate.
internal sealed class CoverThumbnailCache
{
    private const long DiskBudget = 128L * 1024 * 1024;
    private readonly SemaphoreSlim _workers = new(3);
    private int _writes;

    public async Task<SoftwareBitmap> ReadAsync(string path, int pixels, bool thumbnail, CancellationToken token)
    {
        await _workers.WaitAsync(token);
        try
        {
            // Even reading file metadata can block on the library drive.
            return await Task.Run(() => ReadCoreAsync(path, pixels, thumbnail, token), token);
        }
        finally
        {
            _workers.Release();
        }
    }

    private async Task<SoftwareBitmap> ReadCoreAsync(string path, int pixels, bool thumbnail, CancellationToken token)
    {
        var file = new FileInfo(path);
        var length = file.Length;
        var modified = file.LastWriteTimeUtc.Ticks;
        string? cachePath = null;
        if (thumbnail)
        {
            try
            {
                var directory = Path.Combine(ApplicationData.Current.LocalCacheFolder.Path, "CoverThumbnails-v1");
                var key = $"{file.FullName}\n{length}\n{modified}\n{pixels}";
                cachePath = Path.Combine(directory, Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(key))) + ".thumb");
                if (File.Exists(cachePath))
                {
                    return await DecodeAsync(cachePath, pixels, token);
                }
            }
            catch (Exception ex) when (ex is not OperationCanceledException)
            {
                AppLog.Warn("Cover thumbnail cache read failed, decoding original", ex);
            }
        }

        var bitmap = await DecodeAsync(file.FullName, pixels, token);
        if (cachePath is not null && !token.IsCancellationRequested)
        {
            try
            {
                await SaveThumbnailAsync(cachePath, bitmap, file.Extension);
                if (Interlocked.Increment(ref _writes) % 64 == 1)
                {
                    TrimCache(Path.GetDirectoryName(cachePath)!);
                }
            }
            catch (Exception ex)
            {
                AppLog.Warn("Cover thumbnail cache write failed", ex);
            }
        }

        return bitmap;
    }

    private static async Task<SoftwareBitmap> DecodeAsync(string path, int pixels, CancellationToken token)
    {
        using var file = File.OpenRead(path);
        using var stream = file.AsRandomAccessStream();
        var decoder = await BitmapDecoder.CreateAsync(stream).AsTask(token);
        double width = decoder.PixelWidth;
        double height = decoder.PixelHeight;
        // UniformToFill needs enough pixels on the short side. Bound the long side
        // too, so an unusually wide booklet cannot allocate an enormous bitmap.
        var scale = Math.Min(1, Math.Min(pixels / Math.Min(width, height), 3 * pixels / Math.Max(width, height)));
        var transform = new BitmapTransform
        {
            ScaledWidth = (uint)Math.Max(1, Math.Round(width * scale)),
            ScaledHeight = (uint)Math.Max(1, Math.Round(height * scale)),
            InterpolationMode = BitmapInterpolationMode.Fant
        };
        return await decoder.GetSoftwareBitmapAsync(
            BitmapPixelFormat.Bgra8, BitmapAlphaMode.Premultiplied, transform,
            ExifOrientationMode.RespectExifOrientation, ColorManagementMode.ColorManageToSRgb).AsTask(token);
    }

    private static async Task SaveThumbnailAsync(string path, SoftwareBitmap bitmap, string extension)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        var temp = path + "." + Guid.NewGuid().ToString("N") + ".tmp";
        try
        {
            using (var file = File.Create(temp))
            using (var stream = file.AsRandomAccessStream())
            {
                var codec = extension.ToLowerInvariant() is ".jpg" or ".jpeg"
                    ? BitmapEncoder.JpegEncoderId
                    : BitmapEncoder.PngEncoderId;
                var encoder = await BitmapEncoder.CreateAsync(codec, stream);
                encoder.SetSoftwareBitmap(bitmap);
                await encoder.FlushAsync();
            }

            File.Move(temp, path, overwrite: true);
        }
        finally
        {
            File.Delete(temp);
        }
    }

    private static void TrimCache(string directory)
    {
        long used = 0;
        foreach (var file in new DirectoryInfo(directory).EnumerateFiles("*.thumb").OrderByDescending(f => f.LastWriteTimeUtc))
        {
            used += file.Length;
            if (used > DiskBudget)
            {
                file.Delete();
            }
        }
    }
}
