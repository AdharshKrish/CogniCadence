package com.example.audio

import java.util.Locale

/**
 * Pure-Kotlin offline English-to-IPA G2P phonemizer mapped to Kokoro-82M v1.0's
 * exact 178-symbol IPA token vocabulary, with built-in pronunciation rules for
 * Cybersecurity, AI, and general English vocabulary.
 */
object KokoroPhonemizer {

    // Official Kokoro-82M v1.0 IPA vocabulary mapping
    private val vocab: Map<Char, Long> = buildMap {
        put(';', 1L); put(':', 2L); put(',', 3L); put('.', 4L); put('!', 5L); put('?', 6L)
        put('—', 9L); put('…', 10L); put('"', 11L); put('(', 12L); put(')', 13L)
        put('“', 14L); put('”', 15L); put(' ', 16L)
        put('\u0303', 17L); put('ʣ', 18L); put('ʥ', 19L); put('ʦ', 20L); put('ʨ', 21L)
        put('ᵝ', 22L); put('\uAB67', 23L)
        put('A', 24L); put('I', 25L); put('O', 31L); put('Q', 33L); put('S', 35L)
        put('T', 36L); put('W', 39L); put('Y', 41L); put('ᵊ', 42L)
        put('a', 43L); put('b', 44L); put('c', 45L); put('d', 46L); put('e', 47L)
        put('f', 48L); put('h', 50L); put('i', 51L); put('j', 52L); put('k', 53L)
        put('l', 54L); put('m', 55L); put('n', 56L); put('o', 57L); put('p', 58L)
        put('q', 59L); put('r', 60L); put('s', 61L); put('t', 62L); put('u', 63L)
        put('v', 64L); put('w', 65L); put('x', 66L); put('y', 67L); put('z', 68L)
        put('ɑ', 69L); put('ɐ', 70L); put('ɒ', 71L); put('æ', 72L); put('β', 75L)
        put('ɔ', 76L); put('ɕ', 77L); put('ç', 78L); put('ɖ', 80L); put('ð', 81L)
        put('ʤ', 82L); put('ə', 83L); put('ɚ', 85L); put('ɛ', 86L); put('ɜ', 87L)
        put('ɟ', 90L); put('ɡ', 92L); put('ɥ', 99L); put('ɨ', 101L); put('ɪ', 102L)
        put('ʝ', 103L); put('ɯ', 110L); put('ɰ', 111L); put('ŋ', 112L); put('ɳ', 113L)
        put('ɲ', 114L); put('ɴ', 115L); put('ø', 116L); put('ɸ', 118L); put('θ', 119L)
        put('œ', 120L); put('ɹ', 123L); put('ɾ', 125L); put('ɻ', 126L); put('ʁ', 128L)
        put('ɽ', 129L); put('ʂ', 130L); put('ʃ', 131L); put('ʈ', 132L); put('ʧ', 133L)
        put('ʊ', 135L); put('ʋ', 136L); put('ʌ', 138L); put('ɣ', 139L); put('ɤ', 140L)
        put('χ', 142L); put('ʎ', 143L); put('ʒ', 147L); put('ʔ', 148L)
        put('ˈ', 156L); put('ˌ', 157L); put('ː', 158L); put('ʰ', 162L); put('ʲ', 164L)
        put('↓', 169L); put('→', 171L); put('↗', 172L); put('↘', 173L); put('ᵻ', 177L)
    }

    // Curated lexicon for high-frequency English & Cybersecurity/AI technical terms
    private val lexicon: Map<String, String> = mapOf(
        // High-frequency English words
        "the" to "ðə", "a" to "ə", "an" to "æn", "and" to "ænd", "of" to "ʌv",
        "to" to "tuː", "in" to "ɪn", "is" to "ɪz", "you" to "juː", "that" to "ðæt",
        "it" to "ɪt", "for" to "fɔɹ", "on" to "ɑn", "are" to "ɑɹ", "as" to "æz",
        "with" to "wɪð", "his" to "hɪz", "they" to "ðeɪ", "i" to "aɪ", "at" to "æt",
        "be" to "biː", "this" to "ðɪs", "have" to "hæv", "from" to "fɹʌm", "or" to "ɔɹ",
        "one" to "wʌn", "two" to "tuː", "three" to "θɹiː", "four" to "fɔɹ", "five" to "faɪv",
        "by" to "baɪ", "not" to "nɑt", "but" to "bʌt", "what" to "wʌt", "all" to "ɔːl",
        "were" to "wɜɹ", "we" to "wiː", "when" to "wɛn", "your" to "jɔɹ", "can" to "kæn",
        "there" to "ðɛɹ", "use" to "juːz", "each" to "iːʧ", "which" to "wɪʧ", "how" to "haʊ",
        "their" to "ðɛɹ", "if" to "ɪf", "will" to "wɪl", "about" to "əˈbaʊt", "out" to "aʊt",
        "many" to "ˈmɛni", "then" to "ðɛn", "them" to "ðɛm", "these" to "ðiːz", "so" to "soʊ",
        "some" to "sʌm", "would" to "wʊd", "make" to "meɪk", "like" to "laɪk", "into" to "ˈɪntuː",
        "time" to "taɪm", "has" to "hæz", "look" to "lʊk", "more" to "mɔɹ", "write" to "ɹaɪt",
        "go" to "ɡoʊ", "see" to "siː", "no" to "noʊ", "way" to "weɪ", "could" to "kʊd",
        "people" to "ˈpiːpəl", "my" to "maɪ", "than" to "ðæn", "first" to "fɜɹst", "been" to "bɪn",
        "who" to "huː", "now" to "naʊ", "through" to "θɹuː", "should" to "ʃʊd", "because" to "bɪˈkɔz",
        "where" to "wɛɹ", "between" to "bɪˈtwiːn", "every" to "ˈɛvɹi", "only" to "ˈoʊnli",
        "while" to "waɪl", "listen" to "ˈlɪsən", "listening" to "ˈlɪsənɪŋ", "read" to "ɹiːd",
        "reading" to "ˈɹiːdɪŋ", "learn" to "lɜɹn", "learning" to "ˈlɜɹnɪŋ", "voice" to "vɔɪs",
        "audio" to "ˈɔːdioʊ", "offline" to "ˈɔːflaɪn", "local" to "ˈloʊkəl", "real" to "ɹiːl",
        "speed" to "spiːd", "sentence" to "ˈsɛntəns", "word" to "wɜɹd", "text" to "tɛkst",
        "know" to "noʊ", "think" to "θɪŋk", "also" to "ˈɔːlsoʊ", "over" to "ˈoʊvɚ",
        "such" to "sʌʧ", "take" to "teɪk", "new" to "nuː", "work" to "wɜɹk", "system" to "ˈsɪstəm",
        "does" to "dʌz", "done" to "dʌn", "other" to "ˈʌðɚ", "right" to "ɹaɪt", "high" to "haɪ",
        "light" to "laɪt", "thought" to "θɔːt", "enough" to "ɪˈnʌf", "different" to "ˈdɪfɹənt",
        "memory" to "ˈmɛməɹi", "long" to "lɔŋ", "instead" to "ɪnˈstɛd", "without" to "wɪˈðaʊt",
        "once" to "wʌns", "again" to "əˈɡɛn", "service" to "ˈsɜɹvɪs", "access" to "ˈæksɛs",
        "server" to "ˈsɜɹvɚ", "client" to "ˈklaɪənt", "password" to "ˈpæswɜɹd", "secret" to "ˈsiːkɹət",
        "key" to "kiː", "keys" to "kiːz", "user" to "ˈjuːzɚ", "users" to "ˈjuːzɚz",

        // Cybersecurity & AI domain lexicon
        "cybersecurity" to "ˈsaɪbɚsɪˌkjʊɹəti",
        "security" to "sɪˈkjʊɹəti",
        "kerberos" to "ˈkɜɹbəɹoʊs",
        "kubernetes" to "ˌkuːbɚˈnɛtiːz",
        "oauth" to "ˈoʊɔːθ",
        "encryption" to "ɪnˈkɹɪpʃən",
        "cryptographic" to "ˌkɹɪptəˈɡɹæfɪk",
        "authentication" to "ɔːˌθɛntɪˈkeɪʃən",
        "authorization" to "ˌɔːθəɹəˈzeɪʃən",
        "vulnerability" to "ˌvʌlnəɹəˈbɪləti",
        "network" to "ˈnɛtwɜɹk",
        "protocol" to "ˈpɹoʊtəkɑl",
        "architecture" to "ˈɑɹkɪtɛkʧɚ",
        "neural" to "ˈnjʊɹəl",
        "transformer" to "tɹænsˈfɔɹmɚ",
        "transformers" to "tɹænsˈfɔɹmɚz",
        "attention" to "əˈtɛnʃən",
        "quantization" to "ˌkwɑntəˈzeɪʃən",
        "quantized" to "ˈkwɑntaɪzd",
        "inference" to "ˈɪnfəɹəns",
        "kokoro" to "koʊˈkoʊɹoʊ",
        "onnx" to "ˈɑnɪks",
        "python" to "ˈpaɪθɑn",
        "gemini" to "ˈʤɛmɪnaɪ",
        "cadence" to "ˈkeɪdəns",
        "module" to "ˈmɑʤuːl",
        "database" to "ˈdeɪtəbeɪs",
        "domain" to "doʊˈmeɪn",
        "ticket" to "ˈtɪkət",
        "tickets" to "ˈtɪkəts",
        "query" to "ˈkwɪɹi",
        "queries" to "ˈkwɪɹiz",
        "vector" to "ˈvɛktɚ",
        "vectors" to "ˈvɛktɚz",
        "token" to "ˈtoʊkən",
        "tokens" to "ˈtoʊkənz",
        "matrix" to "ˈmeɪtɹɪks",
        "silicon" to "ˈsɪlɪkən",
        "snapdragon" to "ˈsnæpdɹæɡən",

        // Technical Acronyms
        "ai" to "eɪ aɪ",
        "api" to "eɪ piː aɪ",
        "apis" to "eɪ piː aɪz",
        "npu" to "ɛn piː juː",
        "cpu" to "siː piː juː",
        "gpu" to "ʤiː piː juː",
        "llm" to "ɛl ɛl ɛm",
        "llms" to "ɛl ɛl ɛmz",
        "sql" to "ˈsiːkwəl",
        "tcp" to "tiː siː piː",
        "udp" to "juː diː piː",
        "ssh" to "ɛs ɛs eɪʧ",
        "tls" to "tiː ɛl ɛs",
        "ssl" to "ɛs ɛs ɛl",
        "dns" to "diː ɛn ɛs",
        "http" to "eɪʧ tiː tiː piː",
        "https" to "eɪʧ tiː tiː piː ɛs",
        "aes" to "eɪ iː ɛs",
        "jwt" to "ʤeɪ dʌbəljuː tiː",
        "xss" to "ɛks ɛs ɛs",
        "csrf" to "siː ɛs ɑɹ ɛf",
        "cve" to "siː viː iː",
        "kdc" to "keɪ diː siː",
        "tgt" to "tiː ʤiː tiː",
        "tgs" to "tiː ʤiː ɛs",
        "ntlm" to "ɛn tiː ɛl ɛm",
        "krbtgt" to "kɜɹb tiː ʤiː tiː",
        "url" to "juː ɑɹ ɛl",
        "html" to "eɪʧ tiː ɛm ɛl",
        "pdf" to "piː diː ɛf",
        "docx" to "dɑk ɛks",
        "fp32" to "ɛf piː θɜɹti tuː",
        "int8" to "ɪnt eɪt",
        "tts" to "tiː tiː ɛs",
        "ui" to "juː aɪ"
    )

    fun textToTokenIds(text: String): LongArray {
        val ipa = textToIpa(text)
        val rawTokens = mutableListOf<Long>()
        for (ch in ipa) {
            val id = vocab[ch]
            if (id != null) {
                rawTokens.add(id)
                if (rawTokens.size >= 508) break
            }
        }
        // Kokoro expects [0, ...tokens..., 0]
        val padded = LongArray(rawTokens.size + 2)
        padded[0] = 0L
        for (i in rawTokens.indices) {
            padded[i + 1] = rawTokens[i]
        }
        padded[padded.lastIndex] = 0L
        return padded
    }

    fun textToIpa(text: String): String {
        val sb = StringBuilder()
        val tokenRegex = Regex("[A-Za-z0-9']+|[.,!?;:—\\-()\"]")
        val matches = tokenRegex.findAll(text).toList()

        for ((index, match) in matches.withIndex()) {
            val token = match.value
            val isPunct = token.length == 1 && !token[0].isLetterOrDigit()
            if (isPunct) {
                when (token[0]) {
                    '-' -> sb.append(" — ")
                    else -> sb.append(token[0])
                }
            } else {
                if (index > 0 && sb.isNotEmpty() && sb.last() != ' ') {
                    sb.append(' ')
                }
                sb.append(wordToIpa(token))
            }
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    private fun wordToIpa(rawWord: String): String {
        val lower = rawWord.lowercase(Locale.US).replace("'", "")
        lexicon[lower]?.let { return it }

        // Numbers
        if (lower.all { it.isDigit() }) {
            return lower.map { digitToIpa(it) }.joinToString(" ")
        }

        // Rule-based English G2P fallback
        val out = StringBuilder()
        var i = 0
        val n = lower.length
        while (i < n) {
            val rem = lower.substring(i)
            when {
                rem.startsWith("tion") -> { out.append("ʃən"); i += 4 }
                rem.startsWith("sion") -> { out.append("ʒən"); i += 4 }
                rem.startsWith("ough") -> { out.append("oʊ"); i += 4 }
                rem.startsWith("ight") -> { out.append("aɪt"); i += 4 }
                rem.startsWith("ing") && i + 3 == n -> { out.append("ɪŋ"); i += 3 }
                rem.startsWith("sh") -> { out.append("ʃ"); i += 2 }
                rem.startsWith("ch") -> { out.append("ʧ"); i += 2 }
                rem.startsWith("th") -> { out.append("θ"); i += 2 }
                rem.startsWith("ph") -> { out.append("f"); i += 2 }
                rem.startsWith("wh") -> { out.append("w"); i += 2 }
                rem.startsWith("ng") -> { out.append("ŋ"); i += 2 }
                rem.startsWith("ck") -> { out.append("k"); i += 2 }
                rem.startsWith("qu") -> { out.append("kw"); i += 2 }
                rem.startsWith("ee") || rem.startsWith("ea") -> { out.append("iː"); i += 2 }
                rem.startsWith("oo") -> { out.append("uː"); i += 2 }
                rem.startsWith("ou") || rem.startsWith("ow") -> { out.append("aʊ"); i += 2 }
                rem.startsWith("ai") || rem.startsWith("ay") -> { out.append("eɪ"); i += 2 }
                rem.startsWith("oi") || rem.startsWith("oy") -> { out.append("ɔɪ"); i += 2 }
                rem.startsWith("ar") -> { out.append("ɑɹ"); i += 2 }
                rem.startsWith("er") || rem.startsWith("ir") || rem.startsWith("ur") -> { out.append("ɚ"); i += 2 }
                rem.startsWith("or") -> { out.append("ɔɹ"); i += 2 }
                else -> {
                    val c = lower[i]
                    val next = lower.getOrNull(i + 1)
                    when (c) {
                        'a' -> out.append(if (i + 2 < n && lower[i + 2] == 'e') "eɪ" else "æ")
                        'e' -> if (i < n - 1 || n <= 2) out.append("ɛ")
                        'i' -> out.append(if (i + 2 < n && lower[i + 2] == 'e') "aɪ" else "ɪ")
                        'o' -> out.append(if (i + 2 < n && lower[i + 2] == 'e') "oʊ" else "ɑ")
                        'u' -> out.append("ʌ")
                        'y' -> out.append(if (i == 0) "j" else "i")
                        'c' -> out.append(if (next == 'e' || next == 'i' || next == 'y') "s" else "k")
                        'g' -> out.append(if (next == 'e' || next == 'i' || next == 'y') "ʤ" else "ɡ")
                        'j' -> out.append("ʤ")
                        'r' -> out.append("ɹ")
                        'x' -> out.append("ks")
                        'b', 'd', 'f', 'h', 'k', 'l', 'm', 'n', 'p', 's', 't', 'v', 'w', 'z' -> out.append(c)
                    }
                    i++
                }
            }
        }
        return out.toString()
    }

    private fun digitToIpa(d: Char): String = when (d) {
        '0' -> "ˈzɪɹoʊ"
        '1' -> "wʌn"
        '2' -> "tuː"
        '3' -> "θɹiː"
        '4' -> "fɔɹ"
        '5' -> "faɪv"
        '6' -> "sɪks"
        '7' -> "ˈsɛvən"
        '8' -> "eɪt"
        '9' -> "naɪn"
        else -> ""
    }
}
