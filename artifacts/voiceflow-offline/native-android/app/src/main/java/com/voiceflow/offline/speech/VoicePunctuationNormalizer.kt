package com.voiceflow.offline.speech

object VoicePunctuationNormalizer {
    private data class Command(val phrases: List<String>, val symbol: String)

    fun normalize(text: String, language: VoiceLanguage): String {
        var value = text.trim()
        if (value.isEmpty()) return value

        commandsFor(language)
            .sortedByDescending { command -> command.phrases.maxOf { it.length } }
            .forEach { command ->
                command.phrases.forEach { phrase ->
                    val pattern = Regex(
                        "(?<!\\S)${Regex.escape(phrase)}(?=\\s|$|[,.!?;:।])",
                        RegexOption.IGNORE_CASE,
                    )
                    value = value.replace(pattern, command.symbol)
                }
            }

        value = value
            .replace(Regex("[ \\t]+([,.!?;:।])"), "$1")
            .replace(Regex("([,.!?;:।])(?=\\S)"), "$1 ")
            .replace(Regex("[ \\t]{2,}"), " ")
            .replace(Regex(" *\\n *"), "\n")
            .trim()

        return value
    }

    fun append(current: String, incoming: String, language: VoiceLanguage): String {
        val next = normalize(incoming, language)
        if (next.isBlank()) return current
        if (current.isBlank()) return next
        if (next.first() in ",.!?;:।)\u201d\u2019\n") {
            return current.trimEnd() + next
        }
        return "${current.trimEnd()} $next"
    }

    private fun commandsFor(language: VoiceLanguage): List<Command> {
        val common = listOf(
            Command(listOf("colon", "কোলন", "कोलन"), ":"),
            Command(listOf("semicolon", "সেমিকোলন", "सेमीकोलन"), ";"),
            Command(listOf("dash", "ড্যাশ", "डैश"), "—"),
            Command(listOf("open quote", "উদ্ধৃতি শুরু", "उद्धरण शुरू"), "“"),
            Command(listOf("close quote", "উদ্ধৃতি শেষ", "उद्धरण समाप्त"), "”"),
            Command(listOf("open bracket", "বন্ধনী শুরু", "कोष्ठक शुरू"), "("),
            Command(listOf("close bracket", "বন্ধনী শেষ", "कोष्ठक समाप्त"), ")"),
            Command(listOf("new paragraph", "নতুন অনুচ্ছেদ", "नया पैराग्राफ"), "\n\n"),
            Command(listOf("new line", "নতুন লাইন", "नई लाइन", "अगली लाइन"), "\n"),
        )

        return when (language) {
            VoiceLanguage.BENGALI -> common + listOf(
                Command(listOf("দাঁড়ি", "দাড়ি", "পূর্ণচ্ছেদ"), "।"),
                Command(listOf("কমা"), ","),
                Command(listOf("প্রশ্নবোধক"), "?"),
                Command(listOf("বিস্ময়বোধক", "বিস্ময়বোধক"), "!"),
            )
            VoiceLanguage.HINDI -> common + listOf(
                Command(listOf("पूर्णविराम", "दण्ड", "दंड"), "।"),
                Command(listOf("अल्पविराम"), ","),
                Command(listOf("प्रश्नवाचक चिन्ह", "प्रश्नवाचक"), "?"),
                Command(listOf("विस्मयादिबोधक"), "!"),
            )
            VoiceLanguage.ENGLISH -> common + listOf(
                Command(listOf("full stop", "period"), "."),
                Command(listOf("comma"), ","),
                Command(listOf("question mark"), "?"),
                Command(listOf("exclamation mark"), "!"),
            )
        }
    }
}