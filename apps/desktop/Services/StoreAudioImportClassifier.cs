using System.Globalization;
using System.IO.Compression;
using System.Text;
using System.Text.RegularExpressions;

namespace Audixa.Desktop.Services;

public sealed record StoreTrackImportSource(
    string FilePath,
    string? ZipPath,
    string ZipEntryName,
    string DisplayName,
    string SortKey,
    long ByteLength,
    long CompressedByteLength,
    DateTimeOffset? LastModified,
    StoreZipEntryNameEncoding ZipEntryNameEncoding)
{
    public static StoreTrackImportSource FromFile(string path)
    {
        var fileInfo = new FileInfo(path);
        return new StoreTrackImportSource(
            path,
            null,
            "",
            Path.GetFileName(path),
            path,
            fileInfo.Exists ? fileInfo.Length : 0,
            0,
            fileInfo.Exists ? new DateTimeOffset(fileInfo.LastWriteTime) : null,
            StoreZipEntryNameEncoding.Default);
    }

    public static StoreTrackImportSource FromZipEntry(
        string zipPath,
        string entryName,
        string displayName,
        long byteLength,
        long compressedByteLength = 0,
        DateTimeOffset? lastModified = null,
        StoreZipEntryNameEncoding zipEntryNameEncoding = StoreZipEntryNameEncoding.Default)
    {
        return new StoreTrackImportSource("", zipPath, entryName, displayName, $"{zipPath}/{entryName}", byteLength, compressedByteLength, lastModified, zipEntryNameEncoding);
    }
}

public enum StoreZipEntryNameEncoding
{
    Default,
    Cp932
}

public sealed record StoreArchiveEntryInfo(
    string ZipPath,
    string FullName,
    string Name,
    string Extension,
    long ByteLength,
    long CompressedByteLength,
    DateTimeOffset? LastModified,
    StoreZipEntryNameEncoding ZipEntryNameEncoding);

public sealed record StoreClassifiedAudioSource(
    StoreTrackImportSource Source,
    string ContentKey,
    bool Selected,
    string Reason);

public static partial class StoreAudioImportClassifier
{
    public static IReadOnlyList<StoreArchiveEntryInfo> ReadArchiveEntriesFromZip(string zipPath)
    {
        Encoding.RegisterProvider(CodePagesEncodingProvider.Instance);
        var defaultEntries = ReadArchiveEntriesFromZip(zipPath, StoreZipEntryNameEncoding.Default);
        var defaultScore = ScoreZipEntryNames(defaultEntries.Select(entry => entry.FullName));
        var cp932Entries = ReadArchiveEntriesFromZip(zipPath, StoreZipEntryNameEncoding.Cp932);
        var cp932Score = ScoreZipEntryNames(cp932Entries.Select(entry => entry.FullName));
        return cp932Score < defaultScore ? cp932Entries : defaultEntries;
    }

    public static IReadOnlyList<StoreTrackImportSource> ReadAudioEntriesFromZip(
        string zipPath,
        Func<string, bool> isImportableAudioFile)
    {
        return ReadArchiveEntriesFromZip(zipPath)
            .Where(entry => isImportableAudioFile(entry.FullName))
            .Select(entry => StoreTrackImportSource.FromZipEntry(
                zipPath,
                entry.FullName,
                entry.Name,
                entry.ByteLength,
                entry.CompressedByteLength,
                entry.LastModified,
                entry.ZipEntryNameEncoding))
            .ToList();
    }

    public static IReadOnlyList<StoreTrackImportSource> SelectDistinctAudioSources(IEnumerable<StoreTrackImportSource> sources)
    {
        return ClassifyAudioSources(sources)
            .Where(item => item.Selected)
            .Select(item => item.Source)
            .ToList();
    }

    public static IReadOnlyList<StoreClassifiedAudioSource> ClassifyAudioSources(IEnumerable<StoreTrackImportSource> sources)
    {
        return sources
            .Select(source => new CandidateStoreAudioSource(source, CreateContentKey(source), EffectRank(source), VariantRank(source), FormatRank(source), source.ByteLength))
            .GroupBy(item => item.ContentKey, StringComparer.OrdinalIgnoreCase)
            .OrderBy(group => group.Key, StringComparer.CurrentCultureIgnoreCase)
            .SelectMany(CreateClassifiedGroup)
            .ToList();
    }

    public static ZipArchive OpenZipArchiveWithBestEntryNameEncoding(string zipPath)
    {
        Encoding.RegisterProvider(CodePagesEncodingProvider.Instance);
        var defaultScore = ScoreZipEntryNames(ReadArchiveEntriesFromZip(zipPath, StoreZipEntryNameEncoding.Default).Select(entry => entry.FullName));
        var cp932Score = ScoreZipEntryNames(ReadArchiveEntriesFromZip(zipPath, StoreZipEntryNameEncoding.Cp932).Select(entry => entry.FullName));
        return cp932Score < defaultScore
            ? OpenZipArchive(zipPath, StoreZipEntryNameEncoding.Cp932)
            : OpenZipArchive(zipPath, StoreZipEntryNameEncoding.Default);
    }

    public static ZipArchive OpenZipArchive(string zipPath, StoreZipEntryNameEncoding entryNameEncoding)
    {
        Encoding.RegisterProvider(CodePagesEncodingProvider.Instance);
        return entryNameEncoding switch
        {
            StoreZipEntryNameEncoding.Cp932 => ZipFile.Open(zipPath, ZipArchiveMode.Read, Encoding.GetEncoding(932)),
            _ => ZipFile.OpenRead(zipPath)
        };
    }

    private static string CreateContentKey(StoreTrackImportSource source)
    {
        var path = string.IsNullOrWhiteSpace(source.ZipEntryName)
            ? source.FilePath
            : source.ZipEntryName;
        var parts = path
            .Split(['/', '\\'], StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries)
            .ToList();
        if (parts.Count == 0)
        {
            return NormalizeKeyText(source.DisplayName);
        }

        var leafKey = "";
        var keyParts = new List<string>();
        for (var index = 0; index < parts.Count; index++)
        {
            var isLeaf = index == parts.Count - 1;
            var part = isLeaf
                ? Path.GetFileNameWithoutExtension(parts[index])
                : parts[index];
            if (!isLeaf && IsFormatSegment(part))
            {
                continue;
            }

            var normalized = NormalizeKeyText(part);
            if (!isLeaf && IsIgnorableFolderSegment(normalized))
            {
                continue;
            }

            if (string.IsNullOrWhiteSpace(normalized) ||
                IsFormatSegment(normalized) ||
                IsEffectSegment(normalized) ||
                IsGenericAudioSegment(normalized))
            {
                continue;
            }

            if (isLeaf && (IsMeaningfulLeafSegment(normalized) ||
                NumericOnlyRegex().IsMatch(normalized) && HasDuplicateVariantContext(path)))
            {
                leafKey = normalized;
                continue;
            }

            keyParts.Add(normalized);
        }

        if (!string.IsNullOrWhiteSpace(leafKey))
        {
            return leafKey;
        }

        return keyParts.Count == 0
            ? NormalizeKeyText(source.DisplayName)
            : string.Join("/", keyParts);
    }

    private static string NormalizeKeyText(string value)
    {
        var normalized = value.Normalize(NormalizationForm.FormKC).ToLower(CultureInfo.InvariantCulture);
        normalized = ExtensionSuffixRegex().Replace(normalized, "");
        normalized = LeadingTrackNumberRegex().Replace(normalized, "$1");
        normalized = FormatTokenRegex().Replace(normalized, "");
        normalized = EffectTokenRegex().Replace(normalized, "");
        normalized = NoiseReductionTokenRegex().Replace(normalized, "");
        normalized = SeparatorRegex().Replace(normalized, "");
        return normalized.Trim();
    }

    private static bool IsIgnorableFolderSegment(string normalized)
    {
        if (string.IsNullOrWhiteSpace(normalized))
        {
            return true;
        }

        var withoutIndex = LeadingFolderIndexRegex().Replace(normalized, "");
        if (string.Equals(withoutIndex, normalized, StringComparison.Ordinal))
        {
            var withoutLeadingDigits = LeadingDigitsRegex().Replace(normalized, "");
            if (!string.Equals(withoutLeadingDigits, normalized, StringComparison.Ordinal))
            {
                var leadingDigitResidue = FolderFillerTokenRegex().Replace(withoutLeadingDigits, "");
                leadingDigitResidue = SeparatorRegex().Replace(leadingDigitResidue, "");
                if (string.IsNullOrWhiteSpace(leadingDigitResidue))
                {
                    return true;
                }
            }
        }

        if (string.IsNullOrWhiteSpace(withoutIndex))
        {
            return true;
        }

        if (IsFormatSegment(withoutIndex) ||
            IsEffectSegment(withoutIndex) ||
            IsGenericAudioSegment(withoutIndex))
        {
            return true;
        }

        var residue = FolderFillerTokenRegex().Replace(withoutIndex, "");
        residue = SeparatorRegex().Replace(residue, "");
        return string.IsNullOrWhiteSpace(residue);
    }

    private static int EffectRank(StoreTrackImportSource source)
    {
        var path = GetPathText(source);
        if (NoEffectRegex().IsMatch(path))
        {
            return 0;
        }

        if (WithEffectRegex().IsMatch(path))
        {
            return 2;
        }

        return 1;
    }

    private static int VariantRank(StoreTrackImportSource source)
    {
        return LowerPriorityVariantRegex().IsMatch(GetPathText(source)) ? 0 : 1;
    }

    private static int FormatRank(StoreTrackImportSource source)
    {
        return Path.GetExtension(source.DisplayName).ToLowerInvariant() switch
        {
            ".flac" => 900,
            ".m4a" or ".aac" => 800,
            ".mp3" => 700,
            ".opus" or ".ogg" => 600,
            ".wma" => 500,
            ".wav" or ".wave" => 100,
            _ => 0
        };
    }

    private static bool IsFormatSegment(string normalized)
    {
        var key = normalized.Normalize(NormalizationForm.FormKC).ToLower(CultureInfo.InvariantCulture);
        if (key is "wav" or "wave" or "mp3" or "flac" or "aac" or "m4a" or "ogg" or "opus" or "wma" or
            "hires" or "highres" or "highresolution" or "ハイレゾ" or "高音質" or "圧縮" or "非圧縮")
        {
            return true;
        }

        return FormatSegmentRegex().IsMatch(key);
    }

    private static bool IsEffectSegment(string normalized)
    {
        return normalized is "se" or "sfx" or "effect" or "effects" or "効果音" or "エフェクト" or "環境音" or
            "seあり" or "se有" or "seなし" or "se無" or "seoff" or "seon" or "nose" or
            "効果音あり" or "効果音有" or "効果音なし" or "効果音無" or
            "環境音あり" or "環境音有" or "環境音なし" or "環境音無";
    }

    private static bool IsGenericAudioSegment(string normalized)
    {
        return normalized is "audio" or "sound" or "sounds" or "voice" or "voices" or "track" or "tracks" or
            "音声" or "音声ファイル" or "音声ファイル版" or "ファイル" or "ファイル版" or "本編" or "main" or "maintrack" or "maintracks" or
            "ver" or "version";
    }

    private static bool IsMeaningfulLeafSegment(string normalized)
    {
        return !string.IsNullOrWhiteSpace(normalized) &&
            !IsFormatSegment(normalized) &&
            !IsEffectSegment(normalized) &&
            !IsGenericAudioSegment(normalized) &&
            !NumericOnlyRegex().IsMatch(normalized);
    }

    private static bool HasDuplicateVariantMarker(string value)
    {
        var normalized = value.Normalize(NormalizationForm.FormKC).ToLower(CultureInfo.InvariantCulture);
        return EffectTokenRegex().IsMatch(normalized) ||
            NoiseReductionTokenRegex().IsMatch(normalized) ||
            LowerPriorityVariantRegex().IsMatch(normalized);
    }

    private static bool HasDuplicateVariantContext(string value)
    {
        var normalized = value.Normalize(NormalizationForm.FormKC).ToLower(CultureInfo.InvariantCulture);
        return HasDuplicateVariantMarker(normalized) ||
            DefaultVariantRegex().IsMatch(normalized);
    }

    private static string GetPathText(StoreTrackImportSource source)
    {
        return (string.IsNullOrWhiteSpace(source.ZipEntryName)
                ? source.FilePath
                : source.ZipEntryName)
            .Normalize(NormalizationForm.FormKC)
            .ToLower(CultureInfo.InvariantCulture);
    }

    private static IReadOnlyList<StoreArchiveEntryInfo> ReadArchiveEntriesFromZip(
        string zipPath,
        StoreZipEntryNameEncoding entryNameEncoding)
    {
        using var archive = OpenZipArchive(zipPath, entryNameEncoding);
        return archive.Entries
            .Where(entry => !string.IsNullOrWhiteSpace(entry.Name))
            .OrderBy(entry => entry.FullName, StringComparer.CurrentCultureIgnoreCase)
            .Select(entry => new StoreArchiveEntryInfo(
                zipPath,
                entry.FullName,
                entry.Name,
                Path.GetExtension(entry.Name),
                entry.Length,
                entry.CompressedLength,
                entry.LastWriteTime,
                entryNameEncoding))
            .ToList();
    }

    private static int ScoreZipEntryNames(IEnumerable<string> entryNames)
    {
        return entryNames.Sum(CountSuspiciousZipNameCharacters);
    }

    private static int CountSuspiciousZipNameCharacters(string value)
    {
        var count = 0;
        foreach (var character in value)
        {
            if (character == '\uFFFD' ||
                character is 'Ã' or 'Â' or '�' or '縺' or '譁' or '荳' or '莉' or '螟' or '蜷' or '繧' or '逕' or '蜿' or '豌' or '鬆' or '闔' or '驥' or '髱' or '鴻')
            {
                count++;
            }
        }

        return count;
    }

    private static IReadOnlyList<StoreClassifiedAudioSource> CreateClassifiedGroup(IGrouping<string, CandidateStoreAudioSource> group)
    {
        var items = group
            .OrderBy(item => item.Source.SortKey, StringComparer.CurrentCultureIgnoreCase)
            .ToList();
        var selected = items
            .OrderByDescending(item => item.EffectRank)
            .ThenByDescending(item => item.VariantRank)
            .ThenByDescending(item => item.FormatRank)
            .ThenBy(item => item.ByteLength <= 0 ? long.MaxValue : item.ByteLength)
            .ThenBy(item => item.Source.SortKey, StringComparer.CurrentCultureIgnoreCase)
            .First();

        return items
            .Select(item => new StoreClassifiedAudioSource(
                item.Source,
                item.ContentKey,
                item.Source.SortKey.Equals(selected.Source.SortKey, StringComparison.OrdinalIgnoreCase),
                CreateDuplicateReason(item, selected)))
            .ToList();
    }

    private static string CreateDuplicateReason(CandidateStoreAudioSource item, CandidateStoreAudioSource selected)
    {
        if (item.Source.SortKey.Equals(selected.Source.SortKey, StringComparison.OrdinalIgnoreCase))
        {
            return "selected";
        }

        if (item.EffectRank != selected.EffectRank)
        {
            return "duplicate_effect_variant";
        }

        if (item.VariantRank != selected.VariantRank)
        {
            return "duplicate_variant";
        }

        if (item.FormatRank != selected.FormatRank ||
            !Path.GetExtension(item.Source.DisplayName).Equals(Path.GetExtension(selected.Source.DisplayName), StringComparison.OrdinalIgnoreCase))
        {
            return "duplicate_format_variant";
        }

        return "duplicate_variant";
    }

    private sealed record CandidateStoreAudioSource(
        StoreTrackImportSource Source,
        string ContentKey,
        int EffectRank,
        int VariantRank,
        int FormatRank,
        long ByteLength);

    [GeneratedRegex(@"\.(wav|wave|flac|mp3|m4a|aac|ogg|opus|wma)$", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant)]
    private static partial Regex ExtensionSuffixRegex();

    [GeneratedRegex(@"(wav|wave|flac|mp3|m4a|aac|ogg|opus|wma|hi[-_ ]?res|high[-_ ]?resolution|ハイレゾ|高音質|24bit|16bit|44\.?1khz|48khz|96khz|192khz|320kbps|256kbps|128kbps)", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant)]
    private static partial Regex FormatTokenRegex();

    [GeneratedRegex(@"(wav|wave|flac|mp3|m4a|aac|ogg|opus|wma|hi[-_ ]?res|high[-_ ]?resolution|ハイレゾ|高音質|圧縮|非圧縮)", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant)]
    private static partial Regex FormatSegmentRegex();

    [GeneratedRegex(@"(no[-_ ]?se|se[-_ ]?on|se[-_ ]?off|seあり|se有り|se有|seなし|se無し|se無|効果音あり|効果音有り|効果音有|効果音なし|効果音無し|効果音無|環境音あり|環境音有り|環境音有|環境音なし|環境音無し|環境音無|環境音カット|エフェクトあり|エフェクト有り|エフェクトなし|エフェクト無し|effecton|effectoff|sfxon|sfxoff|左右反転|反転|声のみver|声のみ|ボイスのみ|voice[-_ ]?only[-_ ]?ver|voice[-_ ]?only|音量抑えめ|音量控えめ|小音量|ボリューム抑えめ)", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant)]
    private static partial Regex EffectTokenRegex();

    [GeneratedRegex(@"(nrあり|nr有り|nr有|nrなし|nr無し|nr無|nr済み|nr済|ノイズ除去済み|ノイズ除去済|ノイズ未除去|ノイズ除去なし|noise[-_ ]?reduction|noise[-_ ]?removed)", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant)]
    private static partial Regex NoiseReductionTokenRegex();

    [GeneratedRegex(@"[\s　_\-‐‑‒–—―\[\]\(\)（）【】「」『』.,，、。:：・]+", RegexOptions.CultureInvariant)]
    private static partial Regex SeparatorRegex();

    [GeneratedRegex(@"^\d{1,3}($|[^\p{L}\p{N}]+)", RegexOptions.CultureInvariant)]
    private static partial Regex LeadingFolderIndexRegex();

    [GeneratedRegex(@"^\d{1,3}", RegexOptions.CultureInvariant)]
    private static partial Regex LeadingDigitsRegex();

    [GeneratedRegex(@"^(?:track|tr)?\s*0*(\d{1,4})(?=\D|$)", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant)]
    private static partial Regex LeadingTrackNumberRegex();

    [GeneratedRegex(@"^\d{1,4}$", RegexOptions.CultureInvariant)]
    private static partial Regex NumericOnlyRegex();

    [GeneratedRegex(@"(音声ファイル|音声|ファイル|ver|version|版|差分|カット|あり|なし|有り|無し|有|無|済み|済)", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant)]
    private static partial Regex FolderFillerTokenRegex();

    [GeneratedRegex(@"(no[-_ ]?se|se[-_ ]?off|seなし|se無し|se無|効果音なし|効果音無し|効果音無|環境音なし|環境音無し|環境音無|環境音カット|エフェクトなし|エフェクト無し|effectoff|sfxoff)", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant)]
    private static partial Regex NoEffectRegex();

    [GeneratedRegex(@"(se[-_ ]?on|seあり|se有り|se有|効果音あり|効果音有り|効果音有|エフェクトあり|エフェクト有り|effecton|sfxon|効果音|エフェクト)", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant)]
    private static partial Regex WithEffectRegex();

    [GeneratedRegex(@"(左右反転|反転|声のみver|声のみ|ボイスのみ|voice[-_ ]?only[-_ ]?ver|voice[-_ ]?only|音量抑えめ|音量控えめ|小音量|ボリューム抑えめ|nrなし|nr無し|nr無|ノイズ未除去|ノイズ除去なし)", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant)]
    private static partial Regex LowerPriorityVariantRegex();

    [GeneratedRegex(@"(通常版|通常ファイル|通常|標準版|標準|original|normal)", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant)]
    private static partial Regex DefaultVariantRegex();
}
