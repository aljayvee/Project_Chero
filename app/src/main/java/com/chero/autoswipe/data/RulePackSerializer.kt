package com.chero.autoswipe.data

enum class RuleImportMode {
    MERGE,
    REPLACE
}

data class RulePackPayload(
    val version: Int = RulePackSerializer.SCHEMA_VERSION,
    val skipButtonKeywords: List<String> = emptyList(),
    val instantAdBadges: List<String> = emptyList(),
    val readyKeywords: List<String> = emptyList(),
    val adKeywords: List<String> = emptyList(),
    val episodeEndKeywords: List<String> = emptyList(),
    val neverSkipKeywords: List<String> = emptyList(),
    /** Per-app rules; null when the file predates them (schema 2), so a restore leaves current app rules alone. */
    val appRuleProfiles: Map<String, AppRuleProfile>? = null
) {
    val totalWords: Int
        get() = skipButtonKeywords.size +
            instantAdBadges.size +
            readyKeywords.size +
            adKeywords.size +
            episodeEndKeywords.size +
            neverSkipKeywords.size +
            (appRuleProfiles?.values?.sumOf { it.wordCount } ?: 0)
}

data class RuleImportSummary(
    val updatedSettings: CheroSettings,
    val totalInFile: Int,
    val appliedCount: Int,
    val mode: RuleImportMode
)

/**
 * Pure-Kotlin JSON serializer/parser for Chero's local rule backups.
 * Avoids android.org.json dependencies so encoding/decoding is 100% deterministic in JVM tests.
 */
object RulePackSerializer {
    const val SCHEMA_VERSION = 3

    private const val KEY_VERSION = "version"
    private const val KEY_APP = "app"
    private const val KEY_SKIP_BUTTONS = "skipButtonKeywords"
    private const val KEY_INSTANT_BADGES = "instantAdBadges"
    private const val KEY_READY_KEYWORDS = "readyKeywords"
    private const val KEY_AD_KEYWORDS = "adKeywords"
    private const val KEY_EPISODE_END = "episodeEndKeywords"
    private const val KEY_NEVER_SKIP = "neverSkipKeywords"
    private const val KEY_APP_PROFILES = "appRuleProfiles"

    fun encode(settings: CheroSettings): String {
        return buildString {
            appendLine("{")
            appendLine("  \"$KEY_APP\": \"ProjectChero\",")
            appendLine("  \"$KEY_VERSION\": $SCHEMA_VERSION,")
            appendStringArrayField(KEY_SKIP_BUTTONS, settings.skipButtonKeywords, trailingComma = true)
            appendStringArrayField(KEY_INSTANT_BADGES, settings.instantAdBadges, trailingComma = true)
            appendStringArrayField(KEY_READY_KEYWORDS, settings.readyKeywords, trailingComma = true)
            appendStringArrayField(KEY_AD_KEYWORDS, settings.adKeywords, trailingComma = true)
            appendStringArrayField(KEY_EPISODE_END, settings.episodeEndKeywords, trailingComma = true)
            appendStringArrayField(KEY_NEVER_SKIP, settings.neverSkipKeywords, trailingComma = true)
            append("  \"$KEY_APP_PROFILES\": ")
            appendLine(toJson(AppRuleProfiles.toJsonValue(settings.appRuleProfiles)))
            append("}")
        }
    }

    /** Parses any JSON text into Maps, Lists, Strings, Numbers, Booleans and nulls. */
    fun parseJson(raw: String): Any? = JsonMiniParser(raw.trim()).parseValue()

    /** Compact JSON for Maps (String keys), Lists, Strings, Numbers, Booleans and null. */
    fun toJson(value: Any?): String = buildString { appendJsonValue(value) }

    private fun StringBuilder.appendJsonValue(value: Any?) {
        when (value) {
            null -> append("null")
            is String -> append('"').append(escapeJsonString(value)).append('"')
            is Number, is Boolean -> append(value.toString())
            is Map<*, *> -> {
                append('{')
                var first = true
                for ((k, v) in value) {
                    if (!first) append(',')
                    first = false
                    append('"').append(escapeJsonString(k.toString())).append("\":")
                    appendJsonValue(v)
                }
                append('}')
            }
            is Iterable<*> -> {
                append('[')
                var first = true
                for (item in value) {
                    if (!first) append(',')
                    first = false
                    appendJsonValue(item)
                }
                append(']')
            }
            else -> append('"').append(escapeJsonString(value.toString())).append('"')
        }
    }

    fun decode(rawJson: String): Result<RulePackPayload> {
        return try {
            val trimmed = rawJson.trim()
            if (trimmed.isEmpty()) {
                return Result.failure(IllegalArgumentException("Backup file is empty."))
            }
            val parsed = JsonMiniParser(trimmed).parseValue()
            val obj = parsed as? Map<*, *>
                ?: return Result.failure(IllegalArgumentException("Backup file must be a JSON object."))

            val recognizedKeys = setOf(
                KEY_SKIP_BUTTONS,
                KEY_INSTANT_BADGES,
                KEY_READY_KEYWORDS,
                KEY_AD_KEYWORDS,
                KEY_EPISODE_END,
                KEY_NEVER_SKIP,
                KEY_APP_PROFILES
            )
            if (obj.keys.none { it in recognizedKeys }) {
                return Result.failure(IllegalArgumentException("No Chero keyword rule lists found in this file."))
            }

            val version = (obj[KEY_VERSION] as? Number)?.toInt() ?: SCHEMA_VERSION
            val payload = RulePackPayload(
                version = version,
                skipButtonKeywords = extractStringList(obj[KEY_SKIP_BUTTONS]),
                instantAdBadges = extractStringList(obj[KEY_INSTANT_BADGES]),
                readyKeywords = extractStringList(obj[KEY_READY_KEYWORDS]),
                adKeywords = extractStringList(obj[KEY_AD_KEYWORDS]),
                episodeEndKeywords = extractStringList(obj[KEY_EPISODE_END]),
                neverSkipKeywords = extractStringList(obj[KEY_NEVER_SKIP]),
                appRuleProfiles = if (obj.containsKey(KEY_APP_PROFILES)) {
                    AppRuleProfiles.fromJsonValue(obj[KEY_APP_PROFILES])
                } else {
                    null
                }
            )
            Result.success(payload)
        } catch (t: Throwable) {
            Result.failure(IllegalArgumentException(t.message ?: "Invalid JSON rule backup.", t))
        }
    }

    fun applyImport(
        settings: CheroSettings,
        payload: RulePackPayload,
        mode: RuleImportMode
    ): RuleImportSummary {
        return when (mode) {
            RuleImportMode.MERGE -> {
                val (skip, skipAdded) = RegionalRulePacks.mergeDistinct(settings.skipButtonKeywords, payload.skipButtonKeywords)
                val (instant, instantAdded) = RegionalRulePacks.mergeDistinct(settings.instantAdBadges, payload.instantAdBadges)
                val (ready, readyAdded) = RegionalRulePacks.mergeDistinct(settings.readyKeywords, payload.readyKeywords)
                val (ad, adAdded) = RegionalRulePacks.mergeDistinct(settings.adKeywords, payload.adKeywords)
                val (episodeEnd, episodeAdded) = RegionalRulePacks.mergeDistinct(settings.episodeEndKeywords, payload.episodeEndKeywords)
                val (neverSkip, neverAdded) = RegionalRulePacks.mergeDistinct(settings.neverSkipKeywords, payload.neverSkipKeywords)
                val profiles = payload.appRuleProfiles?.let {
                    AppRuleProfiles.merge(settings.appRuleProfiles, it)
                } ?: settings.appRuleProfiles
                val profileWordsAdded = (profiles.values.sumOf { it.wordCount } -
                    settings.appRuleProfiles.values.sumOf { it.wordCount }).coerceAtLeast(0)

                RuleImportSummary(
                    updatedSettings = settings.copy(
                        skipButtonKeywords = skip,
                        instantAdBadges = instant,
                        readyKeywords = ready,
                        adKeywords = ad,
                        episodeEndKeywords = episodeEnd,
                        neverSkipKeywords = neverSkip,
                        appRuleProfiles = profiles
                    ),
                    totalInFile = payload.totalWords,
                    appliedCount = skipAdded + instantAdded + readyAdded + adAdded + episodeAdded + neverAdded + profileWordsAdded,
                    mode = mode
                )
            }
            RuleImportMode.REPLACE -> {
                val skip = normalizeList(payload.skipButtonKeywords)
                val instant = normalizeList(payload.instantAdBadges)
                val ready = normalizeList(payload.readyKeywords)
                val ad = normalizeList(payload.adKeywords)
                val episodeEnd = if (payload.version >= 2 || payload.episodeEndKeywords.isNotEmpty()) {
                    normalizeList(payload.episodeEndKeywords)
                } else {
                    settings.episodeEndKeywords
                }
                val neverSkip = normalizeList(payload.neverSkipKeywords)
                // Older backups have no app rules: keep the current ones rather than wiping them
                val profiles = payload.appRuleProfiles?.let { AppRuleProfiles.compact(it) } ?: settings.appRuleProfiles
                val total = skip.size + instant.size + ready.size + ad.size + episodeEnd.size + neverSkip.size +
                    (payload.appRuleProfiles?.let { profiles.values.sumOf { p -> p.wordCount } } ?: 0)

                RuleImportSummary(
                    updatedSettings = settings.copy(
                        skipButtonKeywords = skip,
                        instantAdBadges = instant,
                        readyKeywords = ready,
                        adKeywords = ad,
                        episodeEndKeywords = episodeEnd,
                        neverSkipKeywords = neverSkip,
                        appRuleProfiles = profiles
                    ),
                    totalInFile = payload.totalWords,
                    appliedCount = total,
                    mode = mode
                )
            }
        }
    }

    private fun normalizeList(list: List<String>): List<String> {
        val seen = HashSet<String>()
        val out = ArrayList<String>(list.size)
        for (item in list) {
            val cleaned = item.trim().lowercase()
            if (cleaned.isNotEmpty() && seen.add(cleaned)) {
                out.add(cleaned)
            }
        }
        return out
    }

    private fun extractStringList(raw: Any?): List<String> {
        val list = raw as? List<*> ?: return emptyList()
        return list.mapNotNull { (it as? String)?.trim()?.lowercase()?.takeIf { s -> s.isNotEmpty() } }
            .distinct()
    }

    private fun StringBuilder.appendStringArrayField(
        key: String,
        items: List<String>,
        trailingComma: Boolean
    ) {
        append("  \"")
        append(key)
        append("\": [")
        if (items.isNotEmpty()) {
            appendLine()
            items.forEachIndexed { index, item ->
                append("    \"")
                append(escapeJsonString(item))
                append("\"")
                if (index < items.lastIndex) append(",")
                appendLine()
            }
            append("  ]")
        } else {
            append("]")
        }
        if (trailingComma) append(",")
        appendLine()
    }

    private fun escapeJsonString(input: String): String {
        val sb = StringBuilder(input.length + 8)
        for (ch in input) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append(String.format("\\u%04x", ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        return sb.toString()
    }

    private class JsonMiniParser(private val src: String) {
        private var pos = 0

        fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= src.length) throw IllegalArgumentException("Unexpected end of JSON.")
            val result = when (val ch = src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't', 'f' -> parseBoolean()
                'n' -> parseNull()
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected character '$ch' at position $pos.")
            }
            return result
        }

        private fun parseObject(): Map<String, Any?> {
            expect('{')
            skipWhitespace()
            val map = LinkedHashMap<String, Any?>()
            if (peek() == '}') {
                pos++
                return map
            }
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                expect(':')
                val value = parseValue()
                map[key] = value
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at position $pos.")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            expect('[')
            skipWhitespace()
            val list = ArrayList<Any?>()
            if (peek() == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at position $pos.")
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= src.length) throw IllegalArgumentException("Unterminated escape sequence.")
                        when (val esc = src[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) throw IllegalArgumentException("Invalid Unicode escape.")
                                val hex = src.substring(pos, pos + 4)
                                pos += 4
                                sb.append(hex.toInt(16).toChar())
                            }
                            else -> throw IllegalArgumentException("Invalid escape '\\$esc'.")
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated string literal.")
        }

        private fun parseBoolean(): Boolean {
            return if (src.startsWith("true", pos)) {
                pos += 4
                true
            } else if (src.startsWith("false", pos)) {
                pos += 5
                false
            } else {
                throw IllegalArgumentException("Invalid boolean at position $pos.")
            }
        }

        private fun parseNull(): Any? {
            if (src.startsWith("null", pos)) {
                pos += 4
                return null
            }
            throw IllegalArgumentException("Invalid literal at position $pos.")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (peek() == '-') pos++
            while (pos < src.length && (src[pos].isDigit() || src[pos] == '.' || src[pos] == 'e' || src[pos] == 'E' || src[pos] == '+' || src[pos] == '-')) {
                pos++
            }
            val token = src.substring(start, pos)
            return token.toLongOrNull() ?: token.toDoubleOrNull()
                ?: throw IllegalArgumentException("Invalid number '$token'.")
        }

        private fun skipWhitespace() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        private fun peek(): Char? = if (pos < src.length) src[pos] else null

        private fun expect(expected: Char) {
            if (pos >= src.length || src[pos] != expected) {
                throw IllegalArgumentException("Expected '$expected' at position $pos.")
            }
            pos++
        }
    }
}
