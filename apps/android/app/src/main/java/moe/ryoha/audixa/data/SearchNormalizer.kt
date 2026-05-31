package moe.ryoha.audixa.data

import java.text.Normalizer
import java.util.Locale

object SearchNormalizer {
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
    )

    fun tokens(query: String): List<String> =
        expand(query).split(Regex("\\s+")).filter { it.isNotBlank() }.distinct()

    fun expand(input: String): String {
        val normalized = normalizeKana(input)
        val aliasText = aliases.flatMap { (latin, words) ->
            val joined = words.joinToString(" ") { normalizeKana(it) }
            if (normalized.contains(latin) || words.any { input.contains(it) || normalized.contains(normalizeKana(it)) }) {
                listOf(latin, joined)
            } else {
                emptyList()
            }
        }
        return (listOf(input, normalized, romanizeKana(normalized)) + aliasText)
            .joinToString(" ")
            .lowercase(Locale.JAPAN)
    }

    private fun normalizeKana(input: String): String {
        val nfkc = Normalizer.normalize(input, Normalizer.Form.NFKC)
            .lowercase(Locale.JAPAN)
        return buildString {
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

    private fun romanizeKana(input: String): String {
        val result = StringBuilder()
        var doubleNext = false
        var index = 0
        while (index < input.length) {
            val two = input.substring(index, minOf(index + 2, input.length))
            val romanized = kanaDigraphs[two] ?: kanaSingles[input[index]]
            when {
                input[index] == 'っ' -> doubleNext = true
                romanized != null -> {
                    if (doubleNext && romanized.isNotEmpty()) {
                        result.append(romanized.first())
                    }
                    result.append(romanized)
                    doubleNext = false
                    index += if (kanaDigraphs.containsKey(two)) 2 else 1
                    continue
                }
                else -> {
                    if (input[index].isLetterOrDigit()) {
                        result.append(input[index])
                    } else {
                        result.append(' ')
                    }
                    doubleNext = false
                }
            }
            index += 1
        }
        return result.toString()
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

    private val kanaSingles = mapOf(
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
    )
}
