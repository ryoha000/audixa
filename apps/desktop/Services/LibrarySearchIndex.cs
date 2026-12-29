using System.Runtime.CompilerServices;
using System.Text;
using Audixa.Desktop.Models;

namespace Audixa.Desktop.Services;

// Search text is derived entirely from local metadata. A replaced or deleted Work
// can be collected without waiting for a rebuild of the rest of the index.
internal sealed class LibrarySearchIndex
{
    private readonly ConditionalWeakTable<LibraryWork, Lazy<string>> _documents = new();

    public Task PrepareAsync(IEnumerable<LibraryWork> works)
    {
        // Capture the strings on the owner thread. Indexing can then overlap the
        // first paint, without enumerating collections that the user may edit.
        var pending = works.Select(work => _documents.GetValue(work, Capture)).ToList();
        return Task.Run(() =>
        {
            foreach (var document in pending)
            {
                _ = document.Value;
            }
        });
    }

    public void Invalidate(LibraryWork work) => _documents.Remove(work);

    public bool Matches(LibraryWork work, IReadOnlyList<string> queryTokens)
    {
        if (queryTokens.Count == 0)
        {
            return true;
        }

        var searchable = _documents.GetValue(work, Capture).Value;
        return queryTokens.All(token => searchable.Contains(token, StringComparison.OrdinalIgnoreCase));
    }

    private static Lazy<string> Capture(LibraryWork work)
    {
        var fields = new List<string?>
        {
            work.WorkTitle,
            work.CreatorName,
            work.CreatorLine,
            work.Genre
        };
        fields.AddRange(work.Tags);
        fields.AddRange(work.SearchAliases);
        foreach (var creator in work.Creators)
        {
            fields.Add(creator.Name);
        }

        foreach (var track in work.Tracks)
        {
            fields.Add(track.Title);
            fields.Add(track.CreatorName);
            fields.AddRange(track.SearchAliases);
        }

        return new Lazy<string>(() => CreateSearchableText(fields));
    }

    public static IReadOnlyList<string> CreateSearchTokens(string value)
    {
        return CreateSearchableText([value])
            .Split(' ', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries)
            .Distinct(StringComparer.OrdinalIgnoreCase)
            .ToList();
    }

    private static string CreateSearchableText(IEnumerable<string?> values)
    {
        var tokens = new List<string>();
        foreach (var value in values)
        {
            if (string.IsNullOrWhiteSpace(value))
            {
                continue;
            }

            var normalized = NormalizeSearchText(value);
            if (normalized.Length == 0)
            {
                continue;
            }

            tokens.Add(normalized);
            var romanized = RomanizeKana(normalized);
            if (!string.Equals(normalized, romanized, StringComparison.Ordinal))
            {
                tokens.Add(romanized);
            }
        }

        return string.Join(' ', tokens);
    }

    private static string NormalizeSearchText(string value)
    {
        var normalized = value.Normalize(NormalizationForm.FormKC).ToLowerInvariant();
        var builder = new StringBuilder(normalized.Length);
        foreach (var character in normalized)
        {
            var current = character;
            if (current is >= '\u30A1' and <= '\u30F6')
            {
                current = (char)(current - 0x60);
            }

            builder.Append(char.IsLetterOrDigit(current) || IsKana(current) ? current : ' ');
        }

        return string.Join(' ', builder.ToString()
            .Split(' ', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries));
    }

    private static bool IsKana(char value)
    {
        return value is >= '\u3040' and <= '\u309F';
    }

    private static string RomanizeKana(string value)
    {
        var builder = new StringBuilder(value.Length);
        for (var index = 0; index < value.Length; index++)
        {
            var current = value[index];
            if (current == 'っ' && index + 1 < value.Length)
            {
                var next = RomanizeKanaSyllable(value[index + 1].ToString());
                if (next.Length > 0)
                {
                    builder.Append(next[0]);
                }

                continue;
            }

            if (index + 1 < value.Length)
            {
                var pair = value.Substring(index, 2);
                var romanizedPair = RomanizeKanaSyllable(pair);
                if (romanizedPair.Length > 0)
                {
                    builder.Append(romanizedPair);
                    index++;
                    continue;
                }
            }

            var romanized = RomanizeKanaSyllable(current.ToString());
            builder.Append(romanized.Length == 0 ? current : romanized);
        }

        return builder.ToString();
    }

    private static string RomanizeKanaSyllable(string value)
    {
        return value switch
        {
            "きゃ" => "kya", "きゅ" => "kyu", "きょ" => "kyo",
            "しゃ" => "sha", "しゅ" => "shu", "しょ" => "sho",
            "ちゃ" => "cha", "ちゅ" => "chu", "ちょ" => "cho",
            "にゃ" => "nya", "にゅ" => "nyu", "にょ" => "nyo",
            "ひゃ" => "hya", "ひゅ" => "hyu", "ひょ" => "hyo",
            "みゃ" => "mya", "みゅ" => "myu", "みょ" => "myo",
            "りゃ" => "rya", "りゅ" => "ryu", "りょ" => "ryo",
            "ぎゃ" => "gya", "ぎゅ" => "gyu", "ぎょ" => "gyo",
            "じゃ" => "ja", "じゅ" => "ju", "じょ" => "jo",
            "びゃ" => "bya", "びゅ" => "byu", "びょ" => "byo",
            "ぴゃ" => "pya", "ぴゅ" => "pyu", "ぴょ" => "pyo",
            "あ" => "a", "い" => "i", "う" => "u", "え" => "e", "お" => "o",
            "か" => "ka", "き" => "ki", "く" => "ku", "け" => "ke", "こ" => "ko",
            "さ" => "sa", "し" => "shi", "す" => "su", "せ" => "se", "そ" => "so",
            "た" => "ta", "ち" => "chi", "つ" => "tsu", "て" => "te", "と" => "to",
            "な" => "na", "に" => "ni", "ぬ" => "nu", "ね" => "ne", "の" => "no",
            "は" => "ha", "ひ" => "hi", "ふ" => "fu", "へ" => "he", "ほ" => "ho",
            "ま" => "ma", "み" => "mi", "む" => "mu", "め" => "me", "も" => "mo",
            "や" => "ya", "ゆ" => "yu", "よ" => "yo",
            "ら" => "ra", "り" => "ri", "る" => "ru", "れ" => "re", "ろ" => "ro",
            "わ" => "wa", "を" => "wo", "ん" => "n",
            "が" => "ga", "ぎ" => "gi", "ぐ" => "gu", "げ" => "ge", "ご" => "go",
            "ざ" => "za", "じ" => "ji", "ず" => "zu", "ぜ" => "ze", "ぞ" => "zo",
            "だ" => "da", "ぢ" => "ji", "づ" => "zu", "で" => "de", "ど" => "do",
            "ば" => "ba", "び" => "bi", "ぶ" => "bu", "べ" => "be", "ぼ" => "bo",
            "ぱ" => "pa", "ぴ" => "pi", "ぷ" => "pu", "ぺ" => "pe", "ぽ" => "po",
            "ぁ" => "a", "ぃ" => "i", "ぅ" => "u", "ぇ" => "e", "ぉ" => "o",
            "ゃ" => "ya", "ゅ" => "yu", "ょ" => "yo", "ー" => "",
            _ => ""
        };
    }
}
