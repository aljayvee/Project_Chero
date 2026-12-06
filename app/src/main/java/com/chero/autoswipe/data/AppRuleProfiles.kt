package com.chero.autoswipe.data

/** The six keyword rule lists. [jsonKey] matches the rule backup file format. */
enum class RuleListKind(val jsonKey: String) {
    SKIP_BUTTON("skipButtonKeywords"),
    INSTANT_AD("instantAdBadges"),
    READY("readyKeywords"),
    AD("adKeywords"),
    EPISODE_END("episodeEndKeywords"),
    NEVER_SKIP("neverSkipKeywords");

    companion object {
        fun fromJsonKey(key: String): RuleListKind? = entries.firstOrNull { it.jsonKey == key }
    }
}

/**
 * One app's changes on top of the rules for all apps: extra words that apply only in this app,
 * and global words switched off in this app only.
 */
data class AppRuleProfile(
    val added: Map<RuleListKind, List<String>> = emptyMap(),
    val muted: Map<RuleListKind, List<String>> = emptyMap()
) {
    fun addedWords(kind: RuleListKind): List<String> = added[kind].orEmpty()
    fun mutedWords(kind: RuleListKind): List<String> = muted[kind].orEmpty()

    fun isEmpty(): Boolean = added.values.all { it.isEmpty() } && muted.values.all { it.isEmpty() }

    val wordCount: Int
        get() = added.values.sumOf { it.size } + muted.values.sumOf { it.size }
}

/**
 * Per-app keyword rules. Profiles are keyed by app, not by package, so every TikTok variant
 * (Global, Asia, Lite, Douyin) shares one profile: see [profileKeyFor].
 */
object AppRuleProfiles {

    /** Preset apps share one key (e.g. "tiktok"); any other app is keyed by its package name. */
    fun profileKeyFor(packageName: String): String {
        if (packageName.isBlank()) return ""
        return TargetAppCatalog.presets.firstOrNull { packageName in it.packages }?.id ?: packageName
    }

    /** A readable name for a profile key: the preset's name, or the package name itself. */
    fun labelFor(appKey: String): String =
        TargetAppCatalog.presets.firstOrNull { it.id == appKey }?.displayName ?: appKey

    fun globalList(settings: CheroSettings, kind: RuleListKind): List<String> = when (kind) {
        RuleListKind.SKIP_BUTTON -> settings.skipButtonKeywords
        RuleListKind.INSTANT_AD -> settings.instantAdBadges
        RuleListKind.READY -> settings.readyKeywords
        RuleListKind.AD -> settings.adKeywords
        RuleListKind.EPISODE_END -> settings.episodeEndKeywords
        RuleListKind.NEVER_SKIP -> settings.neverSkipKeywords
    }

    fun withGlobalList(settings: CheroSettings, kind: RuleListKind, words: List<String>): CheroSettings = when (kind) {
        RuleListKind.SKIP_BUTTON -> settings.copy(skipButtonKeywords = words)
        RuleListKind.INSTANT_AD -> settings.copy(instantAdBadges = words)
        RuleListKind.READY -> settings.copy(readyKeywords = words)
        RuleListKind.AD -> settings.copy(adKeywords = words)
        RuleListKind.EPISODE_END -> settings.copy(episodeEndKeywords = words)
        RuleListKind.NEVER_SKIP -> settings.copy(neverSkipKeywords = words)
    }

    /** Global words minus the ones muted for this app, plus this app's own words. */
    fun effectiveList(global: List<String>, profile: AppRuleProfile?, kind: RuleListKind): List<String> {
        if (profile == null) return global
        val muted = profile.mutedWords(kind).map { it.lowercase() }.toHashSet()
        val out = LinkedHashMap<String, String>()
        for (word in global) {
            val key = word.trim().lowercase()
            if (key.isNotEmpty() && key !in muted) out.putIfAbsent(key, word)
        }
        for (word in profile.addedWords(kind)) {
            val key = word.trim().lowercase()
            if (key.isNotEmpty()) out.putIfAbsent(key, word)
        }
        return out.values.toList()
    }

    /** The settings the engine should use while [packageName] is on screen. */
    fun effectiveSettings(settings: CheroSettings, packageName: String): CheroSettings {
        val profile = settings.appRuleProfiles[profileKeyFor(packageName)] ?: return settings
        if (profile.isEmpty()) return settings
        var result = settings
        for (kind in RuleListKind.entries) {
            result = withGlobalList(result, kind, effectiveList(globalList(settings, kind), profile, kind))
        }
        return result
    }

    fun addWord(profile: AppRuleProfile, kind: RuleListKind, word: String): AppRuleProfile {
        val normalized = normalize(word) ?: return profile
        val current = profile.addedWords(kind)
        if (current.any { it.equals(normalized, ignoreCase = true) }) return profile
        // Adding a word back undoes muting it
        return profile.copy(
            added = profile.added + (kind to listOf(normalized) + current),
            muted = profile.muted + (kind to profile.mutedWords(kind).filterNot { it.equals(normalized, ignoreCase = true) })
        )
    }

    /**
     * Adds a word for one app. A word that is already in the all-apps list is just switched back
     * on for this app instead of being stored twice.
     */
    fun addWordForApp(settings: CheroSettings, appKey: String, kind: RuleListKind, word: String): CheroSettings {
        val normalized = normalize(word) ?: return settings
        if (appKey.isBlank()) return settings
        val profile = settings.appRuleProfiles[appKey] ?: AppRuleProfile()
        val inGlobal = globalList(settings, kind).any { it.equals(normalized, ignoreCase = true) }
        val updated = if (inGlobal) setMuted(profile, kind, normalized, false) else addWord(profile, kind, normalized)
        return settings.copy(appRuleProfiles = compact(settings.appRuleProfiles + (appKey to updated)))
    }

    fun removeWord(profile: AppRuleProfile, kind: RuleListKind, word: String): AppRuleProfile {
        return profile.copy(
            added = profile.added + (kind to profile.addedWords(kind).filterNot { it.equals(word.trim(), ignoreCase = true) })
        )
    }

    fun setMuted(profile: AppRuleProfile, kind: RuleListKind, word: String, muted: Boolean): AppRuleProfile {
        val normalized = normalize(word) ?: return profile
        val current = profile.mutedWords(kind).filterNot { it.equals(normalized, ignoreCase = true) }
        val updated = if (muted) current + normalized else current
        return profile.copy(muted = profile.muted + (kind to updated))
    }

    /** Drops empty lists and empty profiles so storage and backups stay tidy. */
    fun compact(profiles: Map<String, AppRuleProfile>): Map<String, AppRuleProfile> {
        val out = LinkedHashMap<String, AppRuleProfile>()
        for ((key, profile) in profiles) {
            if (key.isBlank()) continue
            val cleaned = AppRuleProfile(
                added = profile.added.filterValues { it.isNotEmpty() },
                muted = profile.muted.filterValues { it.isNotEmpty() }
            )
            if (!cleaned.isEmpty()) out[key] = cleaned
        }
        return out
    }

    /** Union of two profile sets, used when merging an imported backup. */
    fun merge(base: Map<String, AppRuleProfile>, incoming: Map<String, AppRuleProfile>): Map<String, AppRuleProfile> {
        val out = LinkedHashMap(base)
        for ((key, extra) in incoming) {
            var profile = out[key] ?: AppRuleProfile()
            for ((kind, words) in extra.added) for (w in words) profile = addWord(profile, kind, w)
            for ((kind, words) in extra.muted) for (w in words) profile = setMuted(profile, kind, w, true)
            out[key] = profile
        }
        return compact(out)
    }

    private fun normalize(word: String): String? = word.trim().lowercase().takeIf { it.isNotEmpty() }

    // --- JSON (shared by settings storage and the rule backup file) ---

    fun toJsonValue(profiles: Map<String, AppRuleProfile>): Map<String, Any> {
        val out = LinkedHashMap<String, Any>()
        for ((key, profile) in compact(profiles)) {
            val obj = LinkedHashMap<String, Any>()
            if (profile.added.isNotEmpty()) obj["added"] = profile.added.mapKeys { it.key.jsonKey }
            if (profile.muted.isNotEmpty()) obj["muted"] = profile.muted.mapKeys { it.key.jsonKey }
            out[key] = obj
        }
        return out
    }

    fun fromJsonValue(raw: Any?): Map<String, AppRuleProfile> {
        val root = raw as? Map<*, *> ?: return emptyMap()
        val out = LinkedHashMap<String, AppRuleProfile>()
        for ((key, value) in root) {
            val appKey = (key as? String)?.trim().orEmpty()
            val obj = value as? Map<*, *> ?: continue
            out[appKey] = AppRuleProfile(
                added = readLists(obj["added"]),
                muted = readLists(obj["muted"])
            )
        }
        return compact(out)
    }

    fun encode(profiles: Map<String, AppRuleProfile>): String = RulePackSerializer.toJson(toJsonValue(profiles))

    fun decode(raw: String?): Map<String, AppRuleProfile> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            fromJsonValue(RulePackSerializer.parseJson(raw))
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    private fun readLists(raw: Any?): Map<RuleListKind, List<String>> {
        val obj = raw as? Map<*, *> ?: return emptyMap()
        val out = LinkedHashMap<RuleListKind, List<String>>()
        for ((key, value) in obj) {
            val kind = (key as? String)?.let { RuleListKind.fromJsonKey(it) } ?: continue
            val words = (value as? List<*>).orEmpty()
                .mapNotNull { (it as? String)?.let(::normalize) }
                .distinct()
            if (words.isNotEmpty()) out[kind] = words
        }
        return out
    }
}
