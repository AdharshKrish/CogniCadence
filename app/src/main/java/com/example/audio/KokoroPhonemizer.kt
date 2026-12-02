package com.example.audio

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Misaki-compatible offline English-to-IPA G2P phonemizer for Kokoro-82M v1.0 ONNX.
 *
 * Kokoro-82M v1.0 was trained on Misaki's IPA inventory where English diphthongs use
 * dedicated uppercase symbols (A=/eɪ/, I=/aɪ/, O=/oʊ/, W=/aʊ/, Y=/ɔɪ/, Q=/əʊ/) and
 * plain i/u (not eSpeak's iː/uː or eɪ/oʊ, which Kokoro interprets as non-English vowels).
 *
 * When Misaki's official `us_gold.json` + `us_silver.json` and `tokenizer.json` are
 * present on disk (downloaded with the voice pack), this phonemizer provides ~170,000+
 * exact dictionary pronunciations with primary/secondary stress and morphological
 * inflection handling, falling back cleanly to pure-Misaki English rules for OOV words.
 */
object KokoroPhonemizer {

    // Verified default Kokoro-82M v1.0 vocab (overridden by downloaded tokenizer.json when available)
    private val defaultVocab: Map<Char, Long> = buildMap {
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

    @Volatile
    private var activeVocab: Map<Char, Long> = defaultVocab

    private val externalGoldLexicon = ConcurrentHashMap<String, String>()
    private val externalSilverLexicon = ConcurrentHashMap<String, String>()

    @Volatile
    private var loadedGoldPath: String? = null

    @Volatile
    private var loadedSilverPath: String? = null

    @Volatile
    private var loadedTokenizerPath: String? = null

    val loadedDictionarySize: Int
        get() = externalGoldLexicon.size + externalSilverLexicon.size

    @Synchronized
    fun ensureAssetsLoaded(tokenizerFile: File?, goldFile: File?, silverFile: File?) {
        if (tokenizerFile != null && tokenizerFile.exists() && loadedTokenizerPath != tokenizerFile.absolutePath) {
            loadTokenizerVocab(tokenizerFile)
            loadedTokenizerPath = tokenizerFile.absolutePath
        }
        if (goldFile != null && goldFile.exists() && loadedGoldPath != goldFile.absolutePath) {
            loadMisakiJsonFile(goldFile, externalGoldLexicon)
            loadedGoldPath = goldFile.absolutePath
        }
        if (silverFile != null && silverFile.exists() && loadedSilverPath != silverFile.absolutePath) {
            loadMisakiJsonFile(silverFile, externalSilverLexicon)
            loadedSilverPath = silverFile.absolutePath
        }
    }

    fun loadTokenizerVocab(file: File) {
        runCatching {
            val root = Json.parseToJsonElement(file.readText(Charsets.UTF_8)).jsonObject
            val vocabObj = (root["model"] as? JsonObject)?.get("vocab") as? JsonObject
                ?: root["vocab"] as? JsonObject
                ?: return
            val parsed = HashMap<Char, Long>(vocabObj.size)
            for ((key, value) in vocabObj) {
                if (key.length == 1) {
                    val id = (value as? JsonPrimitive)?.longOrNull
                    if (id != null) {
                        parsed[key[0]] = id
                    }
                }
            }
            if (parsed.size >= 100) {
                activeVocab = parsed
            }
        }
    }

    fun loadMisakiJsonString(jsonText: String, target: ConcurrentHashMap<String, String> = externalGoldLexicon): Int {
        var added = 0
        runCatching {
            val root = Json.parseToJsonElement(jsonText).jsonObject
            for ((word, rawVal) in root) {
                val phonemes: String? = when (rawVal) {
                    is JsonPrimitive -> if (rawVal.isString) rawVal.content else null
                    is JsonObject -> {
                        val defaultVal = (rawVal["DEFAULT"] as? JsonPrimitive)
                            ?.takeIf { it.isString && it.content.isNotBlank() }
                            ?.content
                        defaultVal ?: rawVal.values
                            .asSequence()
                            .filterIsInstance<JsonPrimitive>()
                            .firstOrNull { it.isString && it.content.isNotBlank() }
                            ?.content
                    }
                    else -> null
                }
                if (!phonemes.isNullOrBlank()) {
                    target[word] = phonemes
                    val lower = word.lowercase(Locale.US)
                    if (!target.containsKey(lower)) {
                        target[lower] = phonemes
                    }
                    added++
                }
            }
        }
        return added
    }

    private fun loadMisakiJsonFile(file: File, target: ConcurrentHashMap<String, String>) {
        runCatching {
            if (file.exists() && file.length() > 1000L) {
                loadMisakiJsonString(file.readText(Charsets.UTF_8), target)
            }
        }
    }

    // Authentic Misaki-format built-in lexicon (always available offline even before download)
    // Uses Misaki diphthong symbols: A=/eɪ/, I=/aɪ/, O=/oʊ/, W=/aʊ/, Y=/ɔɪ/, i=/iː/, u=/uː/
    private val builtinLexicon: Map<String, String> = mapOf(
        // High-frequency English words in exact Misaki US IPA
        "the" to "ðə", "a" to "ə", "an" to "æn", "and" to "ænd", "of" to "ʌv",
        "to" to "tu", "in" to "ɪn", "is" to "ɪz", "you" to "ju", "that" to "ðæt",
        "it" to "ɪt", "for" to "fɔɹ", "on" to "ɑn", "are" to "ɑɹ", "as" to "æz",
        "with" to "wɪð", "his" to "hɪz", "they" to "ðˈA", "i" to "I", "at" to "æt",
        "be" to "bi", "this" to "ðɪs", "have" to "hæv", "from" to "fɹʌm", "or" to "ɔɹ",
        "by" to "bI", "not" to "nɑt", "but" to "bʌt", "what" to "wʌt", "all" to "ˈɔl",
        "were" to "wɜɹ", "we" to "wi", "when" to "wɛn", "your" to "jʊɹ", "can" to "kæn",
        "there" to "ðɛɹ", "use" to "jˈuz", "each" to "ˈiʧ", "which" to "wɪʧ", "how" to "hW",
        "their" to "ðɛɹ", "if" to "ɪf", "will" to "wɪl", "about" to "əˈbWt", "out" to "ˈWt",
        "many" to "mˈɛni", "then" to "ðɛn", "them" to "ðɛm", "these" to "ðiz", "so" to "sO",
        "some" to "sʌm", "would" to "wʊd", "make" to "mˈAk", "like" to "lˈIk", "into" to "ˈɪntu",
        "time" to "tˈIm", "has" to "hæz", "look" to "lˈʊk", "more" to "mˈɔɹ", "write" to "ɹˈIt",
        "go" to "ɡˈO", "see" to "sˈi", "no" to "nˈO", "way" to "wˈA", "could" to "kʊd",
        "people" to "pˈipᵊl", "my" to "mI", "than" to "ðæn", "first" to "fˈɜɹst", "been" to "bɪn",
        "who" to "hu", "now" to "nˈW", "through" to "θɹˈu", "should" to "ʃʊd", "because" to "bɪkˈɔz",
        "where" to "wɛɹ", "between" to "bɪtwˈin", "every" to "ˈɛvɹi", "only" to "ˈOnli",
        "while" to "wˈIl", "welcome" to "wˈɛlkəm", "hello" to "həlˈO",
        "listen" to "lˈɪsᵊn", "listening" to "lˈɪsᵊnɪŋ", "read" to "ɹˈid", "reading" to "ɹˈidɪŋ",
        "learn" to "lˈɜɹn", "learning" to "lˈɜɹnɪŋ", "voice" to "vˈYs", "voices" to "vˈYsᵻz",
        "audio" to "ˈɔdiO", "offline" to "ˈɔflˌIn", "local" to "lˈOkᵊl", "real" to "ɹˈil",
        "speed" to "spˈid", "sentence" to "sˈɛntᵊns", "sentences" to "sˈɛntᵊnsᵻz",
        "word" to "wˈɜɹd", "words" to "wˈɜɹdz", "text" to "tˈɛkst", "speech" to "spˈiʧ",
        "know" to "nˈO", "think" to "θˈɪŋk", "also" to "ˈɔlsO", "over" to "ˈOvɚ",
        "such" to "sʌʧ", "take" to "tˈAk", "new" to "nˈu", "work" to "wˈɜɹk", "system" to "sˈɪstəm",
        "does" to "dˈʌz", "done" to "dˈʌn", "other" to "ˈʌðɚ", "right" to "ɹˈIt", "high" to "hˈI",
        "light" to "lˈIt", "thought" to "θˈɔt", "enough" to "ɪnˈʌf", "different" to "dˈɪfɹənt",
        "memory" to "mˈɛməɹi", "long" to "lˈɔŋ", "instead" to "ɪnstˈɛd", "without" to "wɪðˈWt",
        "once" to "wˈʌns", "again" to "əɡˈɛn", "service" to "sˈɜɹvᵻs", "access" to "ˈæksɛs",
        "server" to "sˈɜɹvɚ", "client" to "klˈIənt", "password" to "pˈæswɜɹd", "secret" to "sˈikɹət",
        "key" to "kˈi", "keys" to "kˈiz", "user" to "jˈuzɚ", "users" to "jˈuzɚz",
        "jump" to "ʤˈʌmp", "highlight" to "hˈIlˌIt", "highlighting" to "hˈIlˌIɾɪŋ",
        "instantly" to "ˈɪnstəntli", "instantaneously" to "ˌɪnstəntˈAniəsli",
        "lets" to "lˈɛts", "any" to "ˈɛni", "study" to "stˈʌdi", "session" to "sˈɛʃᵊn",
        "everything" to "ˈɛvɹiθɪŋ", "something" to "sˈʌmθɪŋ", "nothing" to "nˈʌθɪŋ",
        "pronunciation" to "pɹənˌʌnsiˈAʃᵊn", "engine" to "ˈɛnʤᵻn", "device" to "dɪvˈIs",
        "model" to "mˈɑdᵊl", "models" to "mˈɑdᵊlz", "natural" to "nˈæʧɚəl",

        // Numbers & Contractions
        "zero" to "zˈɪɹO", "one" to "wˈʌn", "two" to "tˈu", "three" to "θɹˈi",
        "four" to "fˈɔɹ", "five" to "fˈIv", "six" to "sˈɪks", "seven" to "sˈɛvən",
        "eight" to "ˈAt", "nine" to "nˈIn", "ten" to "tˈɛn", "eleven" to "ɪlˈɛvən",
        "twelve" to "twˈɛlv", "thirteen" to "θˈɜɹtˈin", "fourteen" to "fˈɔɹtˈin",
        "fifteen" to "fˈɪftˈin", "sixteen" to "sˈɪkstˈin", "seventeen" to "sˈɛvəntˈin",
        "eighteen" to "ˈAtˈin", "nineteen" to "nˈIntˈin", "twenty" to "twˈɛnti",
        "thirty" to "θˈɜɹɾi", "forty" to "fˈɔɹɾi", "fifty" to "fˈɪfti",
        "sixty" to "sˈɪksti", "seventy" to "sˈɛvənti", "eighty" to "ˈAɾi", "ninety" to "nˈInti",
        "hundred" to "hˈʌndɹəd", "thousand" to "θˈWzənd", "million" to "mˈɪljən",
        "billion" to "bˈɪljən",
        "don't" to "dˈOnt", "can't" to "kˈænt", "won't" to "wˈOnt", "it's" to "ˈɪts",
        "i'm" to "ˈIm", "you're" to "jˈʊɹ", "we're" to "wˈɪɹ", "they're" to "ðˈɛɹ",
        "isn't" to "ˈɪzᵊnt", "aren't" to "ˈɑɹnt", "wasn't" to "wˈɑzᵊnt", "doesn't" to "dˈʌzᵊnt",
        "didn't" to "dˈɪdᵊnt", "that's" to "ðˈæts", "there's" to "ðˈɛɹz", "what's" to "wˈʌts",

        // Cybersecurity & AI domain lexicon in exact Misaki notation
        "cybersecurity" to "sˌIbɚsɪkjˈʊɹəɾi",
        "security" to "sɪkjˈʊɹəɾi",
        "kerberos" to "kˈɜɹbɚOs",
        "kerberoasting" to "kˈɜɹbɚOstɪŋ",
        "kubernetes" to "kˌubɚnˈɛɾiz",
        "oauth" to "ˈOˌɔθ",
        "encryption" to "ɪnkɹˈɪpʃᵊn",
        "encrypt" to "ɪnkɹˈɪpt",
        "encrypts" to "ɪnkɹˈɪpts",
        "encrypted" to "ɪnkɹˈɪptᵻd",
        "cryptographic" to "kɹˌɪptəɡɹˈæfɪk",
        "authentication" to "ɔθˌɛntɪkˈAʃᵊn",
        "authorization" to "ˌɔθɚəzˈAʃᵊn",
        "vulnerability" to "vˌʌlnɚəbˈɪləɾi",
        "vulnerabilities" to "vˌʌlnɚəbˈɪləɾiz",
        "network" to "nˈɛtwɜɹk",
        "networks" to "nˈɛtwɜɹks",
        "protocol" to "pɹˈOɾəkɑl",
        "protocols" to "pɹˈOɾəkɑlz",
        "architecture" to "ˈɑɹkɪtɛkʧɚ",
        "neural" to "njˈʊɹəl",
        "transformer" to "tɹænsfˈɔɹmɚ",
        "transformers" to "tɹænsfˈɔɹmɚz",
        "attention" to "ətˈɛnʃᵊn",
        "quantization" to "kwˌɑntəzˈAʃᵊn",
        "quantized" to "kwˈɑntIzd",
        "inference" to "ˈɪnfɚəns",
        "kokoro" to "kOkˈOɹO",
        "onnx" to "ˈɑnɪks",
        "python" to "pˈIθɑn",
        "gemini" to "ʤˈɛmɪnˌI",
        "cadence" to "kˈAdᵊns",
        "module" to "mˈɑʤul",
        "modules" to "mˈɑʤulz",
        "database" to "dˈAɾəbAs",
        "domain" to "dOmˈAn",
        "ticket" to "tˈɪkᵻt",
        "tickets" to "tˈɪkᵻts",
        "query" to "kwˈɪɹi",
        "queries" to "kwˈɪɹiz",
        "vector" to "vˈɛktɚ",
        "vectors" to "vˈɛktɚz",
        "token" to "tˈOkən",
        "tokens" to "tˈOkənz",
        "matrix" to "mˈAtɹɪks",
        "silicon" to "sˈɪlɪkɑn",
        "snapdragon" to "snˈæpdɹæɡən",
        "oryon" to "ɔɹˈIən",
        "hexagon" to "hˈɛksəɡɑn",
        "samsung" to "sˈæmsʌŋ",
        "galaxy" to "ɡˈæləksi",
        "android" to "ˈændɹYd",
        "linux" to "lˈɪnəks",
        "github" to "ɡˈɪthʌb",
        "markdown" to "mˈɑɹkdWn",

        // Technical Acronyms in exact Misaki notation
        "ai" to "ˈA ˈI",
        "api" to "ˈA pˈi ˈI",
        "apis" to "ˈA pˈi ˈIz",
        "npu" to "ˈɛn pˈi jˈu",
        "cpu" to "sˈi pˈi jˈu",
        "gpu" to "ʤˈi pˈi jˈu",
        "llm" to "ˈɛl ˈɛl ˈɛm",
        "llms" to "ˈɛl ˈɛl ˈɛmz",
        "sql" to "sˈikwəl",
        "tcp" to "tˈi sˈi pˈi",
        "udp" to "jˈu dˈi pˈi",
        "ssh" to "ˈɛs ˈɛs ˈAʧ",
        "tls" to "tˈi ˈɛl ˈɛs",
        "ssl" to "ˈɛs ˈɛs ˈɛl",
        "dns" to "dˈi ˈɛn ˈɛs",
        "http" to "ˈAʧ tˈi tˈi pˈi",
        "https" to "ˈAʧ tˈi tˈi pˈi ˈɛs",
        "aes" to "ˈA ˈi ˈɛs",
        "jwt" to "ʤˈA dˈʌbᵊlju tˈi",
        "xss" to "ˈɛks ˈɛs ˈɛs",
        "csrf" to "sˈi ˈɛs ˈɑɹ ˈɛf",
        "cve" to "sˈi vˈi ˈi",
        "kdc" to "kˈA dˈi sˈi",
        "tgt" to "tˈi ʤˈi tˈi",
        "tgs" to "tˈi ʤˈi ˈɛs",
        "ntlm" to "ˈɛn tˈi ˈɛl ˈɛm",
        "krbtgt" to "kˈɜɹb tˈi ʤˈi tˈi",
        "url" to "jˈu ˈɑɹ ˈɛl",
        "html" to "ˈAʧ tˈi ˈɛm ˈɛl",
        "pdf" to "pˈi dˈi ˈɛf",
        "docx" to "dˈɑk ˈɛks",
        "fp32" to "ˈɛf pˈi θˈɜɹɾi tˈu",
        "int8" to "ˈɪnt ˈAt",
        "tts" to "tˈi tˈi ˈɛs",
        "ui" to "jˈu ˈI",
        "os" to "ˈO ˈɛs",
        "ip" to "ˈI pˈi",
        "vpn" to "vˈi pˈi ˈɛn",
        "mfa" to "ˈɛm ˈɛf ˈA",
        "rbac" to "ˈɑɹ bˈi ˈA sˈi",
        "iam" to "ˈI ˈA ˈɛm",
        "owasp" to "ˈOwɑsp",
        "siem" to "sˈɪm",
        "edr" to "ˈi dˈi ˈɑɹ",
        "soc" to "sˈɑk",
        "ram" to "ɹˈæm"
    )

    fun textToTokenIds(text: String): LongArray {
        val ipa = textToIpa(text)
        val vocab = activeVocab
        val rawTokens = mutableListOf<Long>()
        for (ch in ipa) {
            val id = vocab[ch]
            if (id != null) {
                rawTokens.add(id)
                if (rawTokens.size >= 508) break
            }
        }
        val padded = LongArray(rawTokens.size + 2)
        padded[0] = 0L
        for (i in rawTokens.indices) {
            padded[i + 1] = rawTokens[i]
        }
        padded[padded.lastIndex] = 0L
        return padded
    }

    fun textToIpa(text: String): String {
        val normalized = normalizeTextForSpeech(text)
        val sb = StringBuilder()
        val tokenRegex = Regex("[A-Za-z0-9']+|[.,!?;:—\\-()\"“”]")
        val matches = tokenRegex.findAll(normalized).toList()

        for ((index, match) in matches.withIndex()) {
            val token = match.value
            val isPunct = token.length == 1 && !token[0].isLetterOrDigit()
            if (isPunct) {
                when (token[0]) {
                    '-' -> sb.append(", ")
                    else -> sb.append(token[0])
                }
            } else {
                if (index > 0 && sb.isNotEmpty() && sb.last() != ' ') {
                    sb.append(' ')
                }
                sb.append(wordToMisakiIpa(token))
            }
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    private fun normalizeTextForSpeech(raw: String): String {
        return raw
            .replace("’", "'")
            .replace("‘", "'")
            .replace("–", ", ")
            .replace("—", " — ")
            // Replace hyphens between words with spaces so each half gets dictionary lookup
            .replace(Regex("([A-Za-z])-([A-Za-z])"), "$1 $2")
            // Expand decimals like 1.5x or 2.0
            .replace(Regex("(\\d+)\\.(\\d+)")) { m ->
                "${numberToWords(m.groupValues[1])} point ${m.groupValues[2].map { digitWord(it) }.joinToString(" ")}"
            }
            // Expand percentages
            .replace(Regex("(\\d+)%")) { m -> "${numberToWords(m.groupValues[1])} percent" }
            // Expand standalone integers up to 9999
            .replace(Regex("\\b(\\d{1,4})\\b")) { m -> numberToWords(m.groupValues[1]) }
    }

    private fun wordToMisakiIpa(rawWord: String): String {
        val clean = rawWord.trim('\'')
        if (clean.isEmpty()) return ""
        val lower = clean.lowercase(Locale.US)

        // 1. Check curated Cybersecurity/AI & contraction overrides first (for acronyms & domain terms)
        builtinLexicon[lower]?.let { return it }

        // 2. Check Misaki official Gold dictionary (exact case then lowercase)
        externalGoldLexicon[clean]?.let { return it }
        externalGoldLexicon[lower]?.let { return it }

        // 3. Check Misaki official Silver dictionary
        externalSilverLexicon[clean]?.let { return it }
        externalSilverLexicon[lower]?.let { return it }

        // 4. All-caps short acronyms (2-5 letters not in dictionary) -> spell out letter by letter
        if (clean.length in 2..5 && clean.all { it in 'A'..'Z' }) {
            return clean.map { letterNameIpa(it) }.joinToString(" ")
        }

        // 5. Digits fallback
        if (lower.all { it.isDigit() }) {
            return lower.map { lookupExact(digitWord(it)) ?: "" }.joinToString(" ")
        }

        // 6. Possessive 's
        if (lower.endsWith("'s") && lower.length > 2) {
            val base = lower.dropLast(2)
            lookupWithMorphology(base)?.let { baseIpa ->
                return appendPluralSuffix(baseIpa)
            }
        }

        // 7. Morphological inflection lookup against Misaki Gold/Silver dictionaries
        lookupWithMorphology(lower)?.let { return it }

        // 8. Pure-Misaki rule-based English G2P fallback (never emits foreign vowels!)
        return fallbackRuleG2pMisaki(lower)
    }

    private fun lookupExact(word: String): String? {
        return builtinLexicon[word]
            ?: externalGoldLexicon[word]
            ?: externalSilverLexicon[word]
    }

    private fun lookupWithMorphology(lower: String): String? {
        lookupExact(lower)?.let { return it }

        // -ies -> -y (vulnerabilities -> vulnerability)
        if (lower.endsWith("ies") && lower.length > 4) {
            lookupExact(lower.dropLast(3) + "y")?.let { return appendPluralSuffix(it) }
        }
        // -es / -s plurals & 3rd-person singular
        if (lower.endsWith("es") && lower.length > 3) {
            lookupExact(lower.dropLast(2))?.let { return appendPluralSuffix(it) }
            lookupExact(lower.dropLast(1))?.let { return appendPluralSuffix(it) }
        }
        if (lower.endsWith("s") && !lower.endsWith("ss") && lower.length > 3) {
            lookupExact(lower.dropLast(1))?.let { return appendPluralSuffix(it) }
        }
        // -ed past tense
        if (lower.endsWith("ed") && lower.length > 4) {
            val stem2 = lower.dropLast(2)
            val stem1 = lower.dropLast(1)
            val baseIpa = lookupExact(stem2)
                ?: lookupExact(stem1)
                ?: (if (stem2.length > 2 && stem2.last() == stem2[stem2.lastIndex - 1]) lookupExact(stem2.dropLast(1)) else null)
                ?: (if (lower.endsWith("ied")) lookupExact(lower.dropLast(3) + "y") else null)
            if (baseIpa != null) {
                return appendPastSuffix(baseIpa)
            }
        }
        // -ing participle
        if (lower.endsWith("ing") && lower.length > 5) {
            val stem = lower.dropLast(3)
            val baseIpa = lookupExact(stem)
                ?: lookupExact(stem + "e")
                ?: (if (stem.length > 2 && stem.last() == stem[stem.lastIndex - 1]) lookupExact(stem.dropLast(1)) else null)
            if (baseIpa != null) {
                return baseIpa + "ɪŋ"
            }
        }
        // -ly adverb
        if (lower.endsWith("ly") && lower.length > 4) {
            val stem = lower.dropLast(2)
            val baseIpa = lookupExact(stem)
                ?: (if (lower.endsWith("ily")) lookupExact(lower.dropLast(3) + "y") else null)
            if (baseIpa != null) {
                return baseIpa + "li"
            }
        }
        // -ness / -ment / -er
        if (lower.endsWith("ness") && lower.length > 5) {
            lookupExact(lower.dropLast(4))?.let { return it + "nəs" }
        }
        if (lower.endsWith("ment") && lower.length > 5) {
            lookupExact(lower.dropLast(4))?.let { return it + "mənt" }
        }
        if (lower.endsWith("er") && lower.length > 4) {
            val stem = lower.dropLast(2)
            val baseIpa = lookupExact(stem) ?: lookupExact(stem + "e")
            if (baseIpa != null) return baseIpa + "ɚ"
        }
        return null
    }

    private fun appendPluralSuffix(baseIpa: String): String {
        val last = baseIpa.lastOrNull() ?: return baseIpa + "z"
        return when (last) {
            's', 'z', 'ʃ', 'ʒ', 'ʧ', 'ʤ' -> baseIpa + "ᵻz"
            'p', 't', 'k', 'f', 'θ' -> baseIpa + "s"
            else -> baseIpa + "z"
        }
    }

    private fun appendPastSuffix(baseIpa: String): String {
        val last = baseIpa.lastOrNull() ?: return baseIpa + "d"
        return when (last) {
            't', 'd', 'ɾ' -> baseIpa + "ᵻd"
            'p', 'k', 'f', 's', 'ʃ', 'ʧ', 'θ' -> baseIpa + "t"
            else -> baseIpa + "d"
        }
    }

    /**
     * Pure-Misaki rule-based English G2P fallback for unseen OOV words.
     * Emits ONLY valid English Misaki symbols (A, I, O, W, Y, i, u, æ, ɛ, ɪ, ɑ, ɔ, ʌ, ʊ, ə, ɚ, ɹ, ɡ, ʧ, ʤ)
     * and inserts primary stress ˈ before the first vowel nucleus so Kokoro renders natural English prosody.
     */
    private fun fallbackRuleG2pMisaki(word: String): String {
        val out = StringBuilder()
        var i = 0
        val n = word.length
        var stressPlaced = false

        fun emitVowel(v: String) {
            if (!stressPlaced) {
                out.append('ˈ')
                stressPlaced = true
            }
            out.append(v)
        }

        // Silent-e detector for single-consonant CVCe patterns (make, time, code, cube)
        val hasMagicE = n >= 4 && word.endsWith("e") && !word.endsWith("le") &&
            !word.endsWith("ee") && !word.endsWith("ie") && !word.endsWith("ue")

        while (i < n) {
            val rem = word.substring(i)
            when {
                // Silent prefixes
                i == 0 && rem.startsWith("kn") -> { out.append('n'); i += 2 }
                i == 0 && rem.startsWith("wr") -> { out.append('ɹ'); i += 2 }
                i == 0 && rem.startsWith("ps") -> { out.append('s'); i += 2 }

                // Common suffixes
                rem == "tion" -> { out.append("ʃᵊn"); i += 4 }
                rem == "sion" -> { out.append("ʒᵊn"); i += 4 }
                rem == "ture" -> { out.append("ʧɚ"); i += 4 }
                rem == "ious" || rem == "eous" -> { out.append("iəs"); i += 4 }
                rem == "ous" -> { out.append("əs"); i += 3 }
                rem == "able" || rem == "ible" -> { out.append("əbᵊl"); i += 4 }
                rem == "ment" -> { out.append("mənt"); i += 4 }
                rem == "ness" -> { out.append("nəs"); i += 4 }
                rem == "ful" -> { out.append("fʊl"); i += 3 }
                rem == "less" -> { out.append("ləs"); i += 4 }
                rem == "ing" && n > 4 -> { out.append("ɪŋ"); i += 3 }
                rem == "le" && i > 0 && word[i - 1] !in "aeiou" -> { out.append("ᵊl"); i += 2 }

                // Multi-letter patterns
                rem.startsWith("igh") -> { emitVowel("I"); i += 3 }
                rem.startsWith("ough") -> { emitVowel("O"); i += 4 }
                rem.startsWith("augh") -> { emitVowel("ɔ"); i += 4 }
                rem.startsWith("tch") -> { out.append('ʧ'); i += 3 }
                rem.startsWith("dge") -> { out.append('ʤ'); i += 3 }
                rem.startsWith("sh") -> { out.append('ʃ'); i += 2 }
                rem.startsWith("ch") -> { out.append('ʧ'); i += 2 }
                rem.startsWith("th") -> { out.append('θ'); i += 2 }
                rem.startsWith("ph") -> { out.append('f'); i += 2 }
                rem.startsWith("wh") -> { out.append('w'); i += 2 }
                rem.startsWith("gh") -> { i += 2 }
                rem.startsWith("ng") -> { out.append('ŋ'); i += 2 }
                rem.startsWith("ck") -> { out.append('k'); i += 2 }
                rem.startsWith("qu") -> { out.append("kw"); i += 2 }
                rem.startsWith("ee") || rem.startsWith("ea") -> { emitVowel("i"); i += 2 }
                rem.startsWith("oo") -> { emitVowel("u"); i += 2 }
                rem.startsWith("ou") || rem.startsWith("ow") -> { emitVowel("W"); i += 2 }
                rem.startsWith("ai") || rem.startsWith("ay") -> { emitVowel("A"); i += 2 }
                rem.startsWith("oi") || rem.startsWith("oy") -> { emitVowel("Y"); i += 2 }
                rem.startsWith("oa") -> { emitVowel("O"); i += 2 }
                rem.startsWith("au") || rem.startsWith("aw") -> { emitVowel("ɔ"); i += 2 }
                rem.startsWith("ew") || rem.startsWith("ue") -> { emitVowel("u"); i += 2 }
                rem.startsWith("ie") -> { emitVowel("i"); i += 2 }
                rem.startsWith("ar") -> { emitVowel("ɑɹ"); i += 2 }
                rem.startsWith("er") || rem.startsWith("ir") || rem.startsWith("ur") -> {
                    if (stressPlaced) out.append('ɚ') else emitVowel("ɜɹ")
                    i += 2
                }
                rem.startsWith("or") -> { emitVowel("ɔɹ"); i += 2 }
                rem.startsWith("al") && (i + 2 == n || word[i + 2] !in "aeiou") -> { emitVowel("ɔl"); i += 2 }

                else -> {
                    val c = word[i]
                    val next = word.getOrNull(i + 1)
                    // Collapse doubled consonants (tt, ll, ss, nn, pp, rr)
                    if (next == c && c !in "aeiou") {
                        i++
                        continue
                    }
                    val isMagicVowel = hasMagicE && i == n - 3 && next != null && next !in "aeiou"
                    when (c) {
                        'a' -> emitVowel(if (isMagicVowel) "A" else "æ")
                        'e' -> {
                            if (i == n - 1 && n > 2) {
                                // Silent trailing e
                            } else {
                                emitVowel(if (isMagicVowel) "i" else "ɛ")
                            }
                        }
                        'i' -> emitVowel(if (isMagicVowel) "I" else "ɪ")
                        'o' -> emitVowel(if (isMagicVowel) "O" else "ɑ")
                        'u' -> emitVowel(if (isMagicVowel) "ju" else "ʌ")
                        'y' -> {
                            if (i == 0) out.append('j')
                            else if (i == n - 1 && n >= 4) out.append('i')
                            else emitVowel("I")
                        }
                        'c' -> out.append(if (next == 'e' || next == 'i' || next == 'y') 's' else 'k')
                        'g' -> out.append(if (next == 'e' || next == 'i' || next == 'y') 'ʤ' else 'ɡ')
                        'j' -> out.append('ʤ')
                        'q' -> out.append('k')
                        'r' -> out.append('ɹ')
                        'x' -> out.append("ks")
                        'b', 'd', 'f', 'h', 'k', 'l', 'm', 'n', 'p', 's', 't', 'v', 'w', 'z' -> out.append(c)
                    }
                    i++
                }
            }
        }
        return out.toString()
    }

    private fun letterNameIpa(ch: Char): String = when (ch) {
        'A' -> "ˈA"; 'B' -> "bˈi"; 'C' -> "sˈi"; 'D' -> "dˈi"; 'E' -> "ˈi"
        'F' -> "ˈɛf"; 'G' -> "ʤˈi"; 'H' -> "ˈAʧ"; 'I' -> "ˈI"; 'J' -> "ʤˈA"
        'K' -> "kˈA"; 'L' -> "ˈɛl"; 'M' -> "ˈɛm"; 'N' -> "ˈɛn"; 'O' -> "ˈO"
        'P' -> "pˈi"; 'Q' -> "kjˈu"; 'R' -> "ˈɑɹ"; 'S' -> "ˈɛs"; 'T' -> "tˈi"
        'U' -> "jˈu"; 'V' -> "vˈi"; 'W' -> "dˈʌbᵊlju"; 'X' -> "ˈɛks"; 'Y' -> "wˈI"; 'Z' -> "zˈi"
        else -> ""
    }

    private fun digitWord(d: Char): String = when (d) {
        '0' -> "zero"; '1' -> "one"; '2' -> "two"; '3' -> "three"; '4' -> "four"
        '5' -> "five"; '6' -> "six"; '7' -> "seven"; '8' -> "eight"; '9' -> "nine"
        else -> ""
    }

    private fun numberToWords(numStr: String): String {
        val value = numStr.toIntOrNull() ?: return numStr
        if (value == 0) return "zero"
        if (value in 1900..2099) {
            val firstTwo = value / 100
            val lastTwo = value % 100
            if (lastTwo == 0) return "${underHundred(firstTwo)} hundred"
            if (firstTwo == 20 && lastTwo < 10) return "two thousand ${underHundred(lastTwo)}"
            return "${underHundred(firstTwo)} ${if (lastTwo < 10) "oh ${underHundred(lastTwo)}" else underHundred(lastTwo)}"
        }
        val parts = mutableListOf<String>()
        var rem = value
        if (rem >= 1000) {
            parts.add("${underHundred(rem / 1000)} thousand")
            rem %= 1000
        }
        if (rem >= 100) {
            parts.add("${underHundred(rem / 100)} hundred")
            rem %= 100
        }
        if (rem > 0) {
            parts.add(underHundred(rem))
        }
        return parts.joinToString(" ")
    }

    private fun underHundred(n: Int): String {
        val ones = arrayOf(
            "", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
            "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen",
            "seventeen", "eighteen", "nineteen"
        )
        val tens = arrayOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
        return when {
            n < 20 -> ones[n]
            n % 10 == 0 -> tens[n / 10]
            else -> "${tens[n / 10]} ${ones[n % 10]}"
        }
    }
}
