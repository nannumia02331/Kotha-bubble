package com.example.core

/**
 * Offline bilingual auto-punctuation engine for Bengali and English speech transcripts.
 * Supports:
 * 1) Spoken punctuation commands in both Bengali and English.
 * 2) Automatic question mark (?) detection for Bengali/English interrogatives.
 * 3) Automatic exclamation mark (!) detection for expressive cues.
 * 4) Bengali dari (।) vs English period (.) based on detected script.
 * 5) Light clause comma insertion & English sentence capitalization + standalone "I".
 */
object AutoPunctuator {

    private val bengaliCharRegex = Regex("[\u0980-\u09FF]")

    private val bengaliCommands = listOf(
        Regex("""[ \t]*(নতুন প্যারাগ্রাফ|নতুন অনুচ্ছেদ)[ \t]*""") to "\n\n",
        Regex("""[ \t]*(নতুন লাইন|পরের লাইন)[ \t]*""") to "\n",
        Regex("""[ \t]*(প্রশ্নবোধক চিহ্ন|প্রশ্ন চিহ্ন|প্রশ্নবোধক)[ \t]*""") to "? ",
        Regex("""[ \t]*(বিস্ময়সূচক চিহ্ন|বিস্ময়সূচক চিহ্ন|বিস্ময়সূচক|বিস্ময়সূচক)[ \t]*""") to "! ",
        Regex("""[ \t]*(দাঁড়ি|দাড়ি|দাড়ি|পূর্ণচ্ছেদ)[ \t]*""") to "। ",
        Regex("""[ \t]*(সেমিকোলন)[ \t]*""") to "; ",
        Regex("""[ \t]*(কোলন)[ \t]*""") to ": ",
        Regex("""[ \t]*(কমা)[ \t]*""") to ", ",
        Regex("""[ \t]*(হাইফেন|ড্যাশ)[ \t]*""") to " - ",
    )

    private val englishCommands = listOf(
        Regex("""[ \t]*\bnew paragraph\b[ \t]*""", RegexOption.IGNORE_CASE) to "\n\n",
        Regex("""[ \t]*\bnew line\b[ \t]*""", RegexOption.IGNORE_CASE) to "\n",
        Regex("""[ \t]*\bquestion mark\b[ \t]*""", RegexOption.IGNORE_CASE) to "? ",
        Regex("""[ \t]*\bexclamation (mark|point)\b[ \t]*""", RegexOption.IGNORE_CASE) to "! ",
        Regex("""[ \t]*\b(full stop|period)\b[ \t]*""", RegexOption.IGNORE_CASE) to ". ",
        Regex("""[ \t]*\bsemicolon\b[ \t]*""", RegexOption.IGNORE_CASE) to "; ",
        Regex("""[ \t]*\bcolon\b[ \t]*""", RegexOption.IGNORE_CASE) to ": ",
        Regex("""[ \t]*\bcomma\b[ \t]*""", RegexOption.IGNORE_CASE) to ", ",
        Regex("""[ \t]*\bhyphen\b[ \t]*""", RegexOption.IGNORE_CASE) to " - ",
    )

    private val bengaliQuestionWords = setOf(
        "কি", "কী", "কে", "কারা", "কাকে", "কাদের", "কার", "কেন", "কখন",
        "কোথায়", "কোথায়", "কীভাবে", "কিভাবে", "কত", "কতক্ষণ", "কতদূর", "কোনটি", "কোনটা", "কবে",
    )

    private val bengaliQuestionEndings = listOf(
        "নাকি", "পারবে কি", "পারবেন কি", "আছো কি", "আছেন কি", "হয়েছে কি", "হয়েছে কি",
        "যাচ্ছো কি", "যাবেন কি", "করছো কি", "করবেন কি", "কেমন আছো", "কেমন আছেন",
    )

    private val englishQuestionStarters = setOf(
        "who", "what", "when", "where", "why", "how", "which", "whose", "whom",
        "is", "are", "was", "were", "am", "do", "does", "did", "can", "could",
        "will", "would", "shall", "should", "have", "has", "had", "may",
    )

    private val bengaliExclamations = setOf(
        "বাহ", "অসাধারণ", "দারুণ", "সাবাশ", "হায়", "হায়", "ওহ", "আরে", "অবিশ্বাস্য", "চমৎকার",
    )

    private val englishExclamations = setOf(
        "wow", "amazing", "awesome", "great", "bravo", "hurray", "congratulations", "fantastic", "incredible",
    )

    private val bengaliClauseStarters = listOf(
        "কিন্তু", "তবে", "তাই", "কারণ", "অথবা", "তাহলে", "অন্যথায়", "অন্যথায়",
    )

    private val englishClauseStarters = listOf(
        "however", "therefore", "because", "although", "meanwhile", "otherwise",
    )

    private val terminalChars = setOf('.', '?', '!', '।', '\n')

    fun process(
        rawText: String,
        preferredLocale: SpeechLocale,
        enableAutoPunctuation: Boolean,
        enableVoiceCommands: Boolean,
    ): String {
        var text = rawText.trim().replace(Regex("""[ \t]+"""), " ")
        if (text.isEmpty()) return ""

        if (enableVoiceCommands) {
            text = applyCommands(text)
        }

        if (!enableAutoPunctuation) {
            return cleanupSpacing(text)
        }

        // Split by newlines so each paragraph/line gets intelligent punctuation
        val paragraphs = text.split("\n")
        val formattedParagraphs = paragraphs.map { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty()) {
                ""
            } else {
                formatLine(trimmed, preferredLocale)
            }
        }

        return formattedParagraphs.joinToString("\n").trimEnd()
    }

    private fun applyCommands(input: String): String {
        var result = input
        for ((pattern, replacement) in bengaliCommands) {
            result = result.replace(pattern, replacement)
        }
        for ((pattern, replacement) in englishCommands) {
            result = result.replace(pattern, replacement)
        }
        return result
    }

    private fun formatLine(line: String, preferredLocale: SpeechLocale): String {
        var working = cleanupSpacing(line)
        val hasBengali = bengaliCharRegex.containsMatchIn(working) || preferredLocale.isBengali

        // Add subtle natural commas before mid-sentence conjunctions if missing
        working = insertNaturalCommas(working, isBengali = hasBengali)

        // Capitalize English segments and standalone "i"
        working = capitalizeEnglishSentences(working)

        // Ensure terminal punctuation if not already present
        val lastChar = working.lastOrNull()
        if (lastChar != null && lastChar !in terminalChars && lastChar != ':' && lastChar != ';') {
            val trimmedNoTrailingComma = working.trimEnd(',', ' ')
            working = trimmedNoTrailingComma + detectEndingPunctuation(trimmedNoTrailingComma, hasBengali)
        }

        return cleanupSpacing(working)
    }

    private fun insertNaturalCommas(line: String, isBengali: Boolean): String {
        var result = line
        val starters = if (isBengali) bengaliClauseStarters else englishClauseStarters
        for (word in starters) {
            val pattern = if (isBengali) {
                Regex("""(?<=[^\s,।?!:;])\s+(?=$word(?:\s|$))""")
            } else {
                Regex("""(?<=[A-Za-z0-9])\s+(?=$word\b)""", RegexOption.IGNORE_CASE)
            }
            // Only insert comma when clause isn't right at the beginning (check index > 12)
            result = pattern.replace(result) { match ->
                if (match.range.first >= 12) ", " else " "
            }
        }
        return result
    }

    private fun detectEndingPunctuation(sentence: String, isBengali: Boolean): String {
        val lastClause = sentence.split(Regex("""[.?!।]""")).lastOrNull()?.trim().orEmpty()
        if (lastClause.isEmpty()) return if (isBengali) "।" else "."

        val tokens = lastClause.split(Regex("""\s+""")).map { it.trim(',', ';', ':') }.filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return if (isBengali) "।" else "."

        val firstLower = tokens.first().lowercase()
        val hasBengaliInClause = bengaliCharRegex.containsMatchIn(lastClause)

        // Check Bengali questions & exclamations
        if (hasBengaliInClause) {
            val lowerClause = lastClause.lowercase()
            if (bengaliQuestionEndings.any { lowerClause.endsWith(it) }) return "?"
            if (tokens.any { it in bengaliQuestionWords }) return "?"
            if (tokens.first() in bengaliExclamations && tokens.size <= 5) return "!"
            return "।"
        }

        // Check English questions & exclamations
        if (firstLower in englishQuestionStarters) return "?"
        if (lastClause.lowercase().endsWith("right") && lastClause.contains(",")) return "?"
        if (firstLower in englishExclamations && tokens.size <= 5) return "!"
        return "."
    }

    private fun capitalizeEnglishSentences(input: String): String {
        // Standalone pronoun "i" -> "I"
        var result = input.replace(Regex("""\bi\b"""), "I")
            .replace(Regex("""\bi'(m|ve|ll|d)\b""", RegexOption.IGNORE_CASE)) { m ->
                "I'${m.groupValues[1].lowercase()}"
            }

        val sb = StringBuilder(result.length)
        var capitalizeNext = true
        for (ch in result) {
            if (capitalizeNext && ch in 'a'..'z') {
                sb.append(ch.uppercaseChar())
                capitalizeNext = false
            } else {
                sb.append(ch)
                if (ch == '.' || ch == '?' || ch == '!' || ch == '।' || ch == '\n') {
                    capitalizeNext = true
                } else if (!ch.isWhitespace()) {
                    capitalizeNext = false
                }
            }
        }
        return sb.toString()
    }

    private fun cleanupSpacing(input: String): String {
        return input
            .replace(Regex("""\s+([,।.?!:;])"""), "$1")
            .replace(Regex("""([,।.?!:;])(?=[^\s\n,।.?!:;])"""), "$1 ")
            .replace(Regex("""[ \t]{2,}"""), " ")
            .replace(Regex(""" *\n *"""), "\n")
            .trim()
    }

    val commandExamplesBn = listOf(
        "“দাঁড়ি”" to "।",
        "“কমা”" to ",",
        "“প্রশ্নবোধক”" to "?",
        "“বিস্ময়সূচক”" to "!",
        "“কোলন”" to ":",
        "“নতুন লাইন”" to "↵",
    )

    val commandExamplesEn = listOf(
        "“full stop”" to ".",
        "“comma”" to ",",
        "“question mark”" to "?",
        "“exclamation mark”" to "!",
        "“colon”" to ":",
        "“new line”" to "↵",
    )
}
