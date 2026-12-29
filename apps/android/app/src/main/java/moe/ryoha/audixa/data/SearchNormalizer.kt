package moe.ryoha.audixa.data

import java.text.Normalizer
import java.util.Locale

object SearchNormalizer {
    private val whitespace = Regex("\\s+")
    private data class Alias(val latin: String, val words: List<String>) {
        private val kana = words.map(::normalizeKana)
        val suffix = " $latin " + kana.joinToString(" ")

        fun matches(input: String, normalized: String): Boolean =
            normalized.contains(latin) || words.any(input::contains) || kana.any(normalized::contains)
    }

    private val aliases = mapOf(
        "voice" to listOf("ボイス", "音声", "声"),
        "audio" to listOf("音声", "オーディオ"),
        "drama" to listOf("ドラマ", "劇"),
        "asmr" to listOf("エーエスエムアール", "癒し", "耳かき"),
        "book" to listOf("本", "ブック", "朗読"),
        "audiobook" to listOf("オーディオブック", "朗読"),
        "sleep" to listOf("睡眠", "寝る", "入眠"),
        "healing" to listOf("癒し", "ヒーリング"),
        "creator" to listOf("作者", "制作者", "サークル"),
        "favorite" to listOf("お気に入り", "好き")
    ).map { (latin, words) -> Alias(latin, words) }

    fun tokens(query: String): List<String> =
        expand(query).split(whitespace).filter { it.isNotBlank() }.distinct()

    /** Split once per edit. All terms must match, with any spelling allowed within each term. */
    fun queryTerms(query: String): List<List<String>> =
        if (query.isBlank()) emptyList() else query.split(whitespace).filter(String::isNotBlank).map(::tokens)

    fun expand(input: String): String {
        val normalized = normalizeKana(input)
        return buildString(input.length * 3 + 16) {
            append(input).append(' ').append(normalized).append(' ')
            appendRomanizedKana(normalized)
            for (alias in aliases) {
                if (alias.matches(input, normalized)) append(alias.suffix)
            }
        }.lowercase(Locale.JAPAN)
    }

    private fun normalizeKana(input: String): String {
        val nfkc = Normalizer.normalize(input, Normalizer.Form.NFKC)
            .lowercase(Locale.JAPAN)
        if (nfkc.none { it in 'ァ'..'ン' }) return nfkc
        return buildString(nfkc.length) {
            for (char in nfkc) {
                append(
                    if (char in 'ァ'..'ン') {
                        (char.code - 0x60).toChar()
                    } else {
                        char
                    }
                )
            }
        }
    }

    private fun StringBuilder.appendRomanizedKana(input: String) {
        var doubleNext = false
        var index = 0
        while (index < input.length) {
            val char = input[index]
            val digraph = if (index + 1 < input.length && input[index + 1] in "ゃゅょ") {
                kanaDigraphs[input.substring(index, index + 2)]
            } else null
            val romanized = digraph ?: kanaTable.getOrNull(char - 'ぁ')
            when {
                char == 'っ' -> doubleNext = true
                romanized != null -> {
                    if (doubleNext && romanized.isNotEmpty()) append(romanized.first())
                    append(romanized)
                    doubleNext = false
                    if (digraph != null) index++
                }
                else -> {
                    append(if (char.isLetterOrDigit()) char else ' ')
                    doubleNext = false
                }
            }
            index += 1
        }
    }

    private val kanaDigraphs = mapOf(
        "きゃ" to "kya", "きゅ" to "kyu", "きょ" to "kyo",
        "しゃ" to "sha", "しゅ" to "shu", "しょ" to "sho",
        "ちゃ" to "cha", "ちゅ" to "chu", "ちょ" to "cho",
        "にゃ" to "nya", "にゅ" to "nyu", "にょ" to "nyo",
        "ひゃ" to "hya", "ひゅ" to "hyu", "ひょ" to "hyo",
        "みゃ" to "mya", "みゅ" to "myu", "みょ" to "myo",
        "りゃ" to "rya", "りゅ" to "ryu", "りょ" to "ryo",
        "ぎゃ" to "gya", "ぎゅ" to "gyu", "ぎょ" to "gyo",
        "じゃ" to "ja", "じゅ" to "ju", "じょ" to "jo",
        "びゃ" to "bya", "びゅ" to "byu", "びょ" to "byo",
        "ぴゃ" to "pya", "ぴゅ" to "pyu", "ぴょ" to "pyo"
    )

    private val kanaTable = mapOf(
        'あ' to "a", 'い' to "i", 'う' to "u", 'え' to "e", 'お' to "o",
        'か' to "ka", 'き' to "ki", 'く' to "ku", 'け' to "ke", 'こ' to "ko",
        'さ' to "sa", 'し' to "shi", 'す' to "su", 'せ' to "se", 'そ' to "so",
        'た' to "ta", 'ち' to "chi", 'つ' to "tsu", 'て' to "te", 'と' to "to",
        'な' to "na", 'に' to "ni", 'ぬ' to "nu", 'ね' to "ne", 'の' to "no",
        'は' to "ha", 'ひ' to "hi", 'ふ' to "fu", 'へ' to "he", 'ほ' to "ho",
        'ま' to "ma", 'み' to "mi", 'む' to "mu", 'め' to "me", 'も' to "mo",
        'や' to "ya", 'ゆ' to "yu", 'よ' to "yo",
        'ら' to "ra", 'り' to "ri", 'る' to "ru", 'れ' to "re", 'ろ' to "ro",
        'わ' to "wa", 'を' to "o", 'ん' to "n",
        'が' to "ga", 'ぎ' to "gi", 'ぐ' to "gu", 'げ' to "ge", 'ご' to "go",
        'ざ' to "za", 'じ' to "ji", 'ず' to "zu", 'ぜ' to "ze", 'ぞ' to "zo",
        'だ' to "da", 'ぢ' to "ji", 'づ' to "zu", 'で' to "de", 'ど' to "do",
        'ば' to "ba", 'び' to "bi", 'ぶ' to "bu", 'べ' to "be", 'ぼ' to "bo",
        'ぱ' to "pa", 'ぴ' to "pi", 'ぷ' to "pu", 'ぺ' to "pe", 'ぽ' to "po",
        'ー' to ""
    ).let { singles ->
        Array('ー' - 'ぁ' + 1) { offset -> singles['ぁ' + offset] }
    }
}
