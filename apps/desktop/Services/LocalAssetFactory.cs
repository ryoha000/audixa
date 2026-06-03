using Audixa.Desktop.Models;

namespace Audixa.Desktop.Services;

public static class LocalAssetFactory
{
    public static LibraryAsset Create(LibraryWork work, string path, string kind, int index)
    {
        var normalizedKind = kind is "audio" or "cover_image" ? kind : "audio";
        var fileInfo = new FileInfo(path);
        return new LibraryAsset
        {
            Id = "asset_" + NormalizeId($"{work.Id}_{normalizedKind}_{index}_{Path.GetFileNameWithoutExtension(path)}"),
            Kind = normalizedKind,
            Path = path,
            FileName = Path.GetFileName(path),
            ByteLength = fileInfo.Exists ? fileInfo.Length : 0
        };
    }

    private static string NormalizeId(string value)
    {
        var chars = value.ToLowerInvariant()
            .Select(character => char.IsAsciiLetterOrDigit(character) ? character : '_')
            .ToArray();
        var normalized = new string(chars).Trim('_');
        while (normalized.Contains("__", StringComparison.Ordinal))
        {
            normalized = normalized.Replace("__", "_", StringComparison.Ordinal);
        }

        return string.IsNullOrWhiteSpace(normalized) ? Guid.NewGuid().ToString("n") : normalized;
    }
}
