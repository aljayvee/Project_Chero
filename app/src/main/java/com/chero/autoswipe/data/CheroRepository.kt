package com.chero.autoswipe.data

import android.content.Context
import android.content.SharedPreferences
import android.util.AtomicFile
import com.chero.autoswipe.engine.SleepTimerPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.time.LocalDate
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

object CheroRepository {
    private const val PREFS_NAME = "chero_prefs_v1"
    private const val DELIMITER = "\u001F"
    const val CURRENT_LEGAL_VERSION = 1

    private const val KEY_MONITORING_ENABLED = "monitoring_enabled"
    private const val KEY_DETECTION_MODE = "detection_mode"
    private const val KEY_AUTO_SWIPE_NO_COUNTDOWN = "auto_swipe_no_countdown"
    private const val KEY_TAP_SKIP_BUTTONS = "tap_skip_buttons"
    private const val KEY_NO_COUNTDOWN_DELAY_MS = "no_countdown_delay_ms"
    private const val KEY_POST_DELAY_MS = "post_delay_ms"
    private const val KEY_COOLDOWN_MS = "cooldown_ms"
    private const val KEY_SWIPE_DURATION_MS = "swipe_duration_ms"
    private const val KEY_SWIPE_START_Y = "swipe_start_y"
    private const val KEY_SWIPE_END_Y = "swipe_end_y"
    private const val KEY_FIXED_INTERVAL_SEC = "fixed_interval_sec"
    private const val KEY_OCR_FALLBACK = "ocr_fallback"
    private const val KEY_KEEP_AWAKE = "keep_awake"
    private const val KEY_SOUND_ON_SWIPE = "sound_on_swipe"
    private const val KEY_VIBRATE_ON_SWIPE = "vibrate_on_swipe"
    private const val KEY_SHOW_PILL = "show_pill"
    private const val KEY_ONLY_IN_TARGET = "only_in_target"
    private const val KEY_DIM_PILL_WATCHING = "dim_pill_watching"
    private const val KEY_PILL_OFFSET_X = "pill_offset_x"
    private const val KEY_PILL_OFFSET_Y = "pill_offset_y"
    private const val KEY_ALLOW_ANY_APP = "allow_any_app"
    private const val KEY_AUTO_PAUSE_INTERACTING = "auto_pause_interacting"
    private const val KEY_PROXIMITY_WAVE = "proximity_wave_enabled"
    private const val KEY_EPISODE_SENSITIVITY = "episode_sensitivity"
    private const val KEY_EPISODE_VISUAL_BACKUP = "episode_visual_backup"
    private const val KEY_TAP_NEXT_EPISODE_BUTTONS = "tap_next_episode_buttons"
    private const val KEY_SLEEP_TIMER_LOCKS_SCREEN = "sleep_timer_locks_screen"
    private const val KEY_SLEEP_TIMER_ENDS_AT_MS = "sleep_timer_ends_at_ms"
    private const val KEY_MUTE_VIDEO_ADS = "mute_video_ads"
    private const val KEY_APP_ACTION_PROFILES = "app_action_profiles"
    private const val KEY_LAST_ACTIVE_TARGET_PKG = "last_active_target_pkg"
    private const val KEY_TARGET_PACKAGES = "target_packages"
    private const val KEY_INSTANT_AD_BADGES = "instant_ad_badges"
    private const val KEY_AD_KEYWORDS = "ad_keywords"
    private const val KEY_READY_KEYWORDS = "ready_keywords"
    private const val KEY_SKIP_BUTTON_KEYWORDS = "skip_button_keywords"
    private const val KEY_EPISODE_END_KEYWORDS = "episode_end_keywords"
    private const val KEY_NEVER_SKIP_KEYWORDS = "never_skip_keywords"
    private const val KEY_APP_RULE_PROFILES = "app_rule_profiles"
    private const val KEY_SKIP_METRICS = "skip_metrics_v1"
    private const val KEY_TOTAL_SWIPES = "total_swipes"
    private const val KEY_SWIPES_TODAY = "swipes_today"
    private const val KEY_SWIPES_TODAY_DATE = "swipes_today_date"
    private const val KEY_ONBOARDING_COMPLETED = "onboarding_completed"
    private const val KEY_LEGAL_ACCEPTED_VERSION = "legal_accepted_version"
    private const val KEY_LEGAL_ACCEPTED_AT_MS = "legal_accepted_at_ms"

    // Recent activity survives restarts in a small file. It lives in no-backup storage so the
    // activity history is never uploaded with the phone's cloud backup.
    private const val LOG_FILE_NAME = "activity_log_v1.json"
    private const val LOG_SAVE_DELAY_MS = 2_000L

    @Volatile
    private var prefs: SharedPreferences? = null
    private val logIdCounter = AtomicLong(1L)

    @Volatile
    private var logFile: AtomicFile? = null
    private val logWriter = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "chero-log-writer").apply { isDaemon = true }
    }
    private var pendingLogSave: ScheduledFuture<*>? = null
    private val logSaveLock = Any()

    private val _settings = MutableStateFlow(CheroSettings())
    val settings: StateFlow<CheroSettings> = _settings.asStateFlow()

    private val _runtimeState = MutableStateFlow(CheroRuntimeState())
    val runtimeState: StateFlow<CheroRuntimeState> = _runtimeState.asStateFlow()

    private val _logs = MutableStateFlow<List<CheroLogEntry>>(emptyList())
    val logs: StateFlow<List<CheroLogEntry>> = _logs.asStateFlow()

    private val _capturedTexts = MutableStateFlow<List<CapturedTextItem>>(emptyList())
    val capturedTexts: StateFlow<List<CapturedTextItem>> = _capturedTexts.asStateFlow()

    // Wall-clock time (System.currentTimeMillis) when the sleep timer pauses Chero; 0 = no timer.
    // Persisted so a service restart still honors a running timer.
    private val _sleepTimerEndsAtMs = MutableStateFlow(0L)
    val sleepTimerEndsAtMs: StateFlow<Long> = _sleepTimerEndsAtMs.asStateFlow()

    private val _neverSkipTeachRequest = MutableStateFlow<NeverSkipTeachRequest?>(null)
    val neverSkipTeachRequest: StateFlow<NeverSkipTeachRequest?> = _neverSkipTeachRequest.asStateFlow()

    private val _hasCompletedOnboarding = MutableStateFlow(false)
    val hasCompletedOnboarding: StateFlow<Boolean> = _hasCompletedOnboarding.asStateFlow()

    private val _hasAcceptedLegalTerms = MutableStateFlow(false)
    val hasAcceptedLegalTerms: StateFlow<Boolean> = _hasAcceptedLegalTerms.asStateFlow()

    @Volatile
    private var skipMetricsState: SkipMetricsState = SkipMetricsState()

    private val _skipBreakdown = MutableStateFlow(
        SkipMetricsTracker.toSnapshot(SkipMetricsState(), LocalDate.now())
    )
    val skipBreakdown: StateFlow<SkipBreakdownSnapshot> = _skipBreakdown.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        _settings.value = loadSettings(sp)
        _sleepTimerEndsAtMs.value = sp.getLong(KEY_SLEEP_TIMER_ENDS_AT_MS, 0L).coerceAtLeast(0L)
        _hasCompletedOnboarding.value = sp.getBoolean(KEY_ONBOARDING_COMPLETED, false)
        _hasAcceptedLegalTerms.value =
            sp.getInt(KEY_LEGAL_ACCEPTED_VERSION, 0) >= CURRENT_LEGAL_VERSION
        val (todayCount, totalCount) = loadSwipeCounts(sp)
        val today = LocalDate.now()
        val loadedMetrics = SkipMetricsTracker.deserialize(sp.getString(KEY_SKIP_METRICS, null))
        skipMetricsState = SkipMetricsTracker.seedTodayIfMissing(loadedMetrics, today, todayCount)
        _skipBreakdown.value = SkipMetricsTracker.toSnapshot(skipMetricsState, today)
        _runtimeState.update {
            it.copy(swipesToday = todayCount, totalSwipes = totalCount)
        }
        loadSavedLog(context)
    }

    private fun loadSavedLog(context: Context) {
        val file = AtomicFile(File(context.applicationContext.noBackupFilesDir, LOG_FILE_NAME))
        logFile = file
        val raw = try {
            file.readFully().toString(Charsets.UTF_8)
        } catch (_: Throwable) {
            null // No log saved yet, or it could not be read
        }
        val restored = ActivityLogCodec.decode(raw, System.currentTimeMillis())
        if (restored.isNotEmpty()) {
            // Anything logged before init (rare) stays on top
            _logs.update { current -> (current + restored).take(ActivityLogCodec.MAX_ENTRIES) }
        }
    }

    private fun scheduleLogSave(delayMs: Long = LOG_SAVE_DELAY_MS) {
        if (logFile == null) return
        synchronized(logSaveLock) {
            pendingLogSave?.cancel(false)
            pendingLogSave = try {
                logWriter.schedule({ writeLogFile() }, delayMs, TimeUnit.MILLISECONDS)
            } catch (_: Throwable) {
                null
            }
        }
    }

    private fun writeLogFile() {
        val file = logFile ?: return
        val entries = _logs.value
        if (entries.isEmpty()) {
            file.delete()
            return
        }
        val bytes = ActivityLogCodec.encode(entries).toByteArray(Charsets.UTF_8)
        var stream: java.io.FileOutputStream? = null
        try {
            stream = file.startWrite()
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (_: Throwable) {
            if (stream != null) file.failWrite(stream)
        }
    }

    /** Saves the log now rather than in a moment; call when Chero's service is shutting down. */
    fun flushLogs() {
        scheduleLogSave(delayMs = 0L)
    }

    fun markOnboardingCompleted() {
        _hasCompletedOnboarding.value = true
        prefs?.edit()?.putBoolean(KEY_ONBOARDING_COMPLETED, true)?.apply()
    }

    fun markLegalTermsAccepted() {
        _hasAcceptedLegalTerms.value = true
        prefs?.edit()
            ?.putInt(KEY_LEGAL_ACCEPTED_VERSION, CURRENT_LEGAL_VERSION)
            ?.putLong(KEY_LEGAL_ACCEPTED_AT_MS, System.currentTimeMillis())
            ?.apply()
    }

    fun updateSettings(transform: (CheroSettings) -> CheroSettings) {
        val updated = transform(_settings.value)
        _settings.value = updated
        prefs?.let { saveSettings(it, updated) }
    }

    fun resetDefaults() {
        val defaults = CheroSettings()
        _settings.value = defaults
        prefs?.let { saveSettings(it, defaults) }
        appendLog("Settings reset to defaults")
    }

    fun addReadyKeyword(keyword: String) {
        val normalized = keyword.trim().lowercase()
        if (normalized.isEmpty()) return
        updateSettings { current ->
            if (current.readyKeywords.any { it.equals(normalized, ignoreCase = true) }) {
                current
            } else {
                current.copy(readyKeywords = listOf(normalized) + current.readyKeywords)
            }
        }
        appendLog("Added ready-to-swipe cue: \"$normalized\"")
    }

    fun removeReadyKeyword(keyword: String) {
        updateSettings { current ->
            current.copy(readyKeywords = current.readyKeywords.filterNot { it.equals(keyword, ignoreCase = true) })
        }
    }

    fun addInstantAdBadge(badge: String) {
        val normalized = badge.trim().lowercase()
        if (normalized.isEmpty()) return
        updateSettings { current ->
            if (current.instantAdBadges.any { it.equals(normalized, ignoreCase = true) }) {
                current
            } else {
                current.copy(instantAdBadges = listOf(normalized) + current.instantAdBadges)
            }
        }
        appendLog("Added instant-skip ad badge: \"$normalized\"")
    }

    fun removeInstantAdBadge(badge: String) {
        updateSettings { current ->
            current.copy(instantAdBadges = current.instantAdBadges.filterNot { it.equals(badge, ignoreCase = true) })
        }
    }

    fun addAdKeyword(keyword: String) {
        val normalized = keyword.trim().lowercase()
        if (normalized.isEmpty()) return
        updateSettings { current ->
            if (current.adKeywords.any { it.equals(normalized, ignoreCase = true) }) {
                current
            } else {
                current.copy(adKeywords = listOf(normalized) + current.adKeywords)
            }
        }
        appendLog("Added ad indicator keyword: \"$normalized\"")
    }

    fun removeAdKeyword(keyword: String) {
        updateSettings { current ->
            current.copy(adKeywords = current.adKeywords.filterNot { it.equals(keyword, ignoreCase = true) })
        }
    }

    fun addSkipButtonKeyword(keyword: String) {
        val normalized = keyword.trim().lowercase()
        if (normalized.isEmpty()) return
        updateSettings { current ->
            if (current.skipButtonKeywords.any { it.equals(normalized, ignoreCase = true) }) {
                current
            } else {
                current.copy(skipButtonKeywords = listOf(normalized) + current.skipButtonKeywords)
            }
        }
        appendLog("Added skip button rule: \"$normalized\"")
    }

    fun removeSkipButtonKeyword(keyword: String) {
        updateSettings { current ->
            current.copy(skipButtonKeywords = current.skipButtonKeywords.filterNot { it.equals(keyword, ignoreCase = true) })
        }
    }

    fun addNeverSkipKeyword(keyword: String) {
        val normalized = keyword.trim().lowercase()
        if (normalized.isEmpty()) return
        updateSettings { current ->
            if (current.neverSkipKeywords.any { it.equals(normalized, ignoreCase = true) }) {
                current
            } else {
                current.copy(neverSkipKeywords = listOf(normalized) + current.neverSkipKeywords)
            }
        }
        appendLog("Added never-skip protection word: \"$normalized\"")
    }

    fun removeNeverSkipKeyword(keyword: String) {
        updateSettings { current ->
            current.copy(neverSkipKeywords = current.neverSkipKeywords.filterNot { it.equals(keyword, ignoreCase = true) })
        }
    }

    // --- Per-app rules (see AppRuleProfiles) ---

    /** Adds [word] to one list for one app only; [appKey] comes from [AppRuleProfiles.profileKeyFor]. */
    fun addAppRuleWord(appKey: String, kind: RuleListKind, word: String) {
        val normalized = word.trim().lowercase()
        if (appKey.isBlank() || normalized.isEmpty()) return
        updateSettings { current -> AppRuleProfiles.addWordForApp(current, appKey, kind, normalized) }
        appendLog("Added \"$normalized\" for ${appRuleLabel(appKey)} only")
    }

    fun removeAppRuleWord(appKey: String, kind: RuleListKind, word: String) {
        if (appKey.isBlank()) return
        updateAppProfile(appKey) { AppRuleProfiles.removeWord(it, kind, word) }
    }

    /** Switches a word from the all-apps list off (or back on) in one app. */
    fun setGlobalWordMuted(appKey: String, kind: RuleListKind, word: String, muted: Boolean) {
        if (appKey.isBlank()) return
        updateAppProfile(appKey) { AppRuleProfiles.setMuted(it, kind, word, muted) }
        val verb = if (muted) "Turned off" else "Turned back on"
        appendLog("$verb \"${word.trim()}\" in ${appRuleLabel(appKey)}")
    }

    fun clearAppRules(appKey: String) {
        if (appKey.isBlank() || appKey !in _settings.value.appRuleProfiles) return
        updateSettings { current -> current.copy(appRuleProfiles = current.appRuleProfiles - appKey) }
        appendLog("Reset ${appRuleLabel(appKey)} rules to match all apps")
    }

    private fun updateAppProfile(appKey: String, transform: (AppRuleProfile) -> AppRuleProfile) {
        updateSettings { current ->
            val profile = current.appRuleProfiles[appKey] ?: AppRuleProfile()
            current.copy(
                appRuleProfiles = AppRuleProfiles.compact(current.appRuleProfiles + (appKey to transform(profile)))
            )
        }
    }

    private fun appRuleLabel(appKey: String): String = AppRuleProfiles.labelFor(appKey)

    /** Starts (or restarts) the sleep timer; Chero pauses itself after [minutes]. */
    fun startSleepTimer(minutes: Int, nowMs: Long = System.currentTimeMillis()) {
        val endsAt = SleepTimerPolicy.endsAt(nowMs, minutes)
        setSleepTimerEndsAt(endsAt)
        appendLog("Sleep timer set: Chero pauses in ${SleepTimerPolicy.presetLabel(minutes)}")
    }

    fun cancelSleepTimer(log: Boolean = true) {
        if (_sleepTimerEndsAtMs.value == 0L) return
        setSleepTimerEndsAt(0L)
        if (log) appendLog("Sleep timer cancelled")
    }

    private fun setSleepTimerEndsAt(endsAtMs: Long) {
        _sleepTimerEndsAtMs.value = endsAtMs
        prefs?.edit()?.putLong(KEY_SLEEP_TIMER_ENDS_AT_MS, endsAtMs)?.apply()
    }

    fun requestNeverSkipTeach(skipReason: String) {
        _neverSkipTeachRequest.value = NeverSkipTeachRequest(
            skipReason = skipReason,
            requestedAtMs = System.currentTimeMillis()
        )
    }

    fun clearNeverSkipTeach() {
        _neverSkipTeachRequest.value = null
    }

    fun addEpisodeEndKeyword(keyword: String) {
        val normalized = keyword.trim().lowercase()
        if (normalized.isEmpty()) return
        updateSettings { current ->
            if (current.episodeEndKeywords.any { it.equals(normalized, ignoreCase = true) }) {
                current
            } else {
                current.copy(episodeEndKeywords = listOf(normalized) + current.episodeEndKeywords)
            }
        }
        appendLog("Added episode-end cue: \"$normalized\"")
    }

    fun removeEpisodeEndKeyword(keyword: String) {
        updateSettings { current ->
            current.copy(episodeEndKeywords = current.episodeEndKeywords.filterNot { it.equals(keyword, ignoreCase = true) })
        }
    }

    fun applyRegionalPack(pack: RegionalRulePack): Int {
        var addedCount = 0
        updateSettings { current ->
            val merged = RegionalRulePacks.mergeInto(current, pack)
            addedCount = merged.newlyAddedCount
            merged.updatedSettings
        }
        appendLog("Merged ${pack.name} preset ($addedCount new words)")
        return addedCount
    }

    fun exportRulesJson(): String {
        return RulePackSerializer.encode(_settings.value)
    }

    fun importRulesPayload(payload: RulePackPayload, mode: RuleImportMode): RuleImportSummary {
        lateinit var summary: RuleImportSummary
        updateSettings { current ->
            summary = RulePackSerializer.applyImport(current, payload, mode)
            summary.updatedSettings
        }
        val modeLabel = if (mode == RuleImportMode.MERGE) "merged" else "replaced"
        appendLog("Rule backup $modeLabel (${summary.appliedCount} words)")
        return summary
    }

    fun setTargetPackages(packages: Set<String>) {
        updateSettings { current ->
            val nextLast = if (current.lastActiveTargetPackage in packages) {
                current.lastActiveTargetPackage
            } else {
                ""
            }
            current.copy(
                targetPackages = packages,
                lastActiveTargetPackage = nextLast
            )
        }
    }

    fun setAppActionProfile(packageName: String, profile: AppActionProfile) {
        if (packageName.isBlank()) return
        updateSettings { current ->
            val next = LinkedHashMap(current.appActionProfiles)
            if (profile == TargetAppCatalog.defaultActionProfile(packageName)) {
                next.remove(packageName)
            } else {
                next[packageName] = profile
            }
            current.copy(appActionProfiles = next)
        }
    }

    fun cycleAppActionProfile(packageName: String): AppActionProfile {
        val currentProfile = TargetAppCatalog.resolveConfiguredProfile(packageName, _settings.value)
        val nextProfile = currentProfile.next()
        setAppActionProfile(packageName, nextProfile)
        return nextProfile
    }

    fun setLastActiveTargetPackage(packageName: String) {
        if (packageName.isBlank()) return
        updateSettings { current ->
            if (current.lastActiveTargetPackage == packageName || !current.targetPackages.contains(packageName)) {
                current
            } else {
                current.copy(lastActiveTargetPackage = packageName)
            }
        }
    }

    fun updateSwipePath(startYFraction: Float, endYFraction: Float) {
        val clampedStart = startYFraction.coerceIn(0.55f, 0.88f)
        val clampedEnd = endYFraction.coerceIn(0.12f, 0.45f)
        if (clampedStart - clampedEnd < 0.15f) return
        updateSettings { current ->
            current.copy(
                swipeStartYFraction = clampedStart,
                swipeEndYFraction = clampedEnd
            )
        }
    }

    fun resetSwipePath() {
        val defaults = CheroSettings()
        updateSettings { current ->
            current.copy(
                swipeStartYFraction = defaults.swipeStartYFraction,
                swipeEndYFraction = defaults.swipeEndYFraction
            )
        }
    }

    fun savePillPosition(offsetX: Int, offsetY: Int) {
        updateSettings { current ->
            if (current.pillOffsetX == offsetX && current.pillOffsetY == offsetY) {
                current
            } else {
                current.copy(pillOffsetX = offsetX, pillOffsetY = offsetY)
            }
        }
    }

    fun toggleMonitoring() {
        updateSettings { it.copy(monitoringEnabled = !it.monitoringEnabled) }
    }

    fun toggleEpisodeAutoNextMode(): DetectionMode {
        var nextMode = DetectionMode.ADS_AND_EPISODES
        updateSettings { current ->
            nextMode = if (current.detectionMode == DetectionMode.ADS_AND_EPISODES) {
                DetectionMode.SMART_AD_COUNTDOWN
            } else {
                DetectionMode.ADS_AND_EPISODES
            }
            current.copy(detectionMode = nextMode)
        }
        return nextMode
    }

    fun updateRuntimeState(transform: (CheroRuntimeState) -> CheroRuntimeState) {
        _runtimeState.update(transform)
    }

    fun recordSwipe(
        reason: String,
        triggerType: SkipTriggerType = SkipTriggerType.COUNTDOWN
    ) {
        val sp = prefs
        val todayDate = LocalDate.now()
        val today = todayDate.toString()
        var todayCount = _runtimeState.value.swipesToday + 1
        val totalCount = _runtimeState.value.totalSwipes + 1

        val nextMetrics = SkipMetricsTracker.record(skipMetricsState, todayDate, triggerType)
        skipMetricsState = nextMetrics
        _skipBreakdown.value = SkipMetricsTracker.toSnapshot(nextMetrics, todayDate)

        if (sp != null) {
            val savedDate = sp.getString(KEY_SWIPES_TODAY_DATE, "")
            todayCount = if (savedDate == today) sp.getInt(KEY_SWIPES_TODAY, 0) + 1 else 1
            sp.edit()
                .putInt(KEY_TOTAL_SWIPES, totalCount)
                .putInt(KEY_SWIPES_TODAY, todayCount)
                .putString(KEY_SWIPES_TODAY_DATE, today)
                .putString(KEY_SKIP_METRICS, SkipMetricsTracker.serialize(nextMetrics))
                .apply()
        }
        _runtimeState.update {
            it.copy(
                swipesToday = todayCount,
                totalSwipes = totalCount,
                lastTriggerReason = reason
            )
        }
        val actionVerb = when (triggerType) {
            SkipTriggerType.SKIP_BUTTON -> "Tapped skip"
            SkipTriggerType.EPISODE_END -> "Next episode"
            else -> "Swiped up"
        }
        appendLog("$actionVerb ($reason)", isSwipeEvent = true)
    }

    fun appendLog(message: String, isSwipeEvent: Boolean = false) {
        try {
            android.util.Log.d("Chero", message)
        } catch (_: Throwable) {
            // Ignored in JVM unit tests where android.util.Log is not mocked
        }
        val entry = CheroLogEntry(
            id = logIdCounter.getAndIncrement(),
            timestampMs = System.currentTimeMillis(),
            message = message,
            isSwipeEvent = isSwipeEvent
        )
        _logs.update { current ->
            (listOf(entry) + current).take(ActivityLogCodec.MAX_ENTRIES)
        }
        scheduleLogSave()
    }

    fun clearLogs() {
        _logs.value = emptyList()
        scheduleLogSave(delayMs = 0L) // An empty log deletes the file
    }

    fun trimTransientMemory(maxLogs: Int = 15, clearCaptured: Boolean = false) {
        _logs.update { current ->
            if (current.size > maxLogs) current.take(maxLogs) else current
        }
        if (clearCaptured && _capturedTexts.value.isNotEmpty()) {
            _capturedTexts.value = emptyList()
        }
    }

    fun saveCapturedTexts(texts: List<String>, source: String) {
        val now = System.currentTimeMillis()
        val items = texts.map { CapturedTextItem(text = it, source = source, capturedAtMs = now) }
        saveCapturedItems(items, source)
    }

    fun saveCapturedItems(items: List<CapturedTextItem>, source: String) {
        val now = System.currentTimeMillis()
        val cleaned = items
            .map { item ->
                item.copy(
                    text = item.text.trim().replace(Regex("\\s+"), " "),
                    capturedAtMs = now
                )
            }
            .filter { it.text.isNotEmpty() && it.text.length <= 120 }
            .distinctBy { "${it.text.lowercase()}|${it.viewId.orEmpty().lowercase()}" }
            .take(40)
        _capturedTexts.value = cleaned
        appendLog("Captured ${cleaned.size} screen nodes via $source")
    }

    private fun loadSwipeCounts(sp: SharedPreferences): Pair<Int, Int> {
        val today = LocalDate.now().toString()
        val savedDate = sp.getString(KEY_SWIPES_TODAY_DATE, "")
        val todayCount = if (savedDate == today) sp.getInt(KEY_SWIPES_TODAY, 0) else 0
        val totalCount = sp.getInt(KEY_TOTAL_SWIPES, 0)
        return todayCount to totalCount
    }

    private fun loadSettings(sp: SharedPreferences): CheroSettings {
        val defaults = CheroSettings()
        val modeName = sp.getString(KEY_DETECTION_MODE, defaults.detectionMode.name)
        val mode = DetectionMode.entries.firstOrNull { it.name == modeName } ?: defaults.detectionMode
        val sensitivityName = sp.getString(KEY_EPISODE_SENSITIVITY, defaults.episodeSensitivity.name)
        val sensitivity = EpisodeSensitivity.entries.firstOrNull { it.name == sensitivityName } ?: defaults.episodeSensitivity
        val packages = sp.getStringSet(KEY_TARGET_PACKAGES, null)?.toSet() ?: defaults.targetPackages
        val instantAdBadges = sp.getString(KEY_INSTANT_AD_BADGES, null)
            ?.split(DELIMITER)
            ?.filter { it.isNotBlank() }
            ?: defaults.instantAdBadges
        val adKeywords = sp.getString(KEY_AD_KEYWORDS, null)
            ?.split(DELIMITER)
            ?.filter { it.isNotBlank() }
            ?: defaults.adKeywords
        val readyKeywords = sp.getString(KEY_READY_KEYWORDS, null)
            ?.split(DELIMITER)
            ?.filter { it.isNotBlank() }
            ?: defaults.readyKeywords
        val skipButtonKeywords = sp.getString(KEY_SKIP_BUTTON_KEYWORDS, null)
            ?.split(DELIMITER)
            ?.filter { it.isNotBlank() }
            ?: defaults.skipButtonKeywords
        val episodeEndKeywords = sp.getString(KEY_EPISODE_END_KEYWORDS, null)
            ?.split(DELIMITER)
            ?.filter { it.isNotBlank() }
            ?: defaults.episodeEndKeywords
        val neverSkipKeywords = sp.getString(KEY_NEVER_SKIP_KEYWORDS, null)
            ?.split(DELIMITER)
            ?.filter { it.isNotBlank() }
            ?: defaults.neverSkipKeywords

        return CheroSettings(
            monitoringEnabled = sp.getBoolean(KEY_MONITORING_ENABLED, defaults.monitoringEnabled),
            detectionMode = mode,
            autoSwipeNoCountdownAds = sp.getBoolean(KEY_AUTO_SWIPE_NO_COUNTDOWN, defaults.autoSwipeNoCountdownAds),
            tapSkipButtons = sp.getBoolean(KEY_TAP_SKIP_BUTTONS, defaults.tapSkipButtons),
            noCountdownSwipeDelayMs = sp.getLong(KEY_NO_COUNTDOWN_DELAY_MS, defaults.noCountdownSwipeDelayMs),
            postCountdownDelayMs = sp.getLong(KEY_POST_DELAY_MS, defaults.postCountdownDelayMs),
            swipeCooldownMs = sp.getLong(KEY_COOLDOWN_MS, defaults.swipeCooldownMs),
            swipeDurationMs = sp.getLong(KEY_SWIPE_DURATION_MS, defaults.swipeDurationMs),
            swipeStartYFraction = sp.getFloat(KEY_SWIPE_START_Y, defaults.swipeStartYFraction),
            swipeEndYFraction = sp.getFloat(KEY_SWIPE_END_Y, defaults.swipeEndYFraction),
            fixedIntervalSeconds = sp.getInt(KEY_FIXED_INTERVAL_SEC, defaults.fixedIntervalSeconds),
            ocrFallbackEnabled = sp.getBoolean(KEY_OCR_FALLBACK, defaults.ocrFallbackEnabled),
            keepScreenAwake = sp.getBoolean(KEY_KEEP_AWAKE, defaults.keepScreenAwake),
            soundOnSwipe = sp.getBoolean(KEY_SOUND_ON_SWIPE, defaults.soundOnSwipe),
            vibrateOnSwipe = sp.getBoolean(KEY_VIBRATE_ON_SWIPE, defaults.vibrateOnSwipe),
            showFloatingPill = sp.getBoolean(KEY_SHOW_PILL, defaults.showFloatingPill),
            onlyShowPillInTargetApp = sp.getBoolean(KEY_ONLY_IN_TARGET, defaults.onlyShowPillInTargetApp),
            dimPillWhileWatching = sp.getBoolean(KEY_DIM_PILL_WATCHING, defaults.dimPillWhileWatching),
            pillOffsetX = sp.getInt(KEY_PILL_OFFSET_X, defaults.pillOffsetX),
            pillOffsetY = sp.getInt(KEY_PILL_OFFSET_Y, defaults.pillOffsetY),
            allowAnyAppForTesting = sp.getBoolean(KEY_ALLOW_ANY_APP, defaults.allowAnyAppForTesting),
            autoPauseWhileInteracting = sp.getBoolean(KEY_AUTO_PAUSE_INTERACTING, defaults.autoPauseWhileInteracting),
            proximityWaveEnabled = sp.getBoolean(KEY_PROXIMITY_WAVE, defaults.proximityWaveEnabled),
            episodeSensitivity = sensitivity,
            episodeVisualBackupEnabled = sp.getBoolean(KEY_EPISODE_VISUAL_BACKUP, defaults.episodeVisualBackupEnabled),
            tapNextEpisodeButtons = sp.getBoolean(KEY_TAP_NEXT_EPISODE_BUTTONS, defaults.tapNextEpisodeButtons),
            sleepTimerLocksScreen = sp.getBoolean(KEY_SLEEP_TIMER_LOCKS_SCREEN, defaults.sleepTimerLocksScreen),
            muteVideoAds = sp.getBoolean(KEY_MUTE_VIDEO_ADS, defaults.muteVideoAds),
            appActionProfiles = decodeAppActionProfiles(sp.getString(KEY_APP_ACTION_PROFILES, null)),
            lastActiveTargetPackage = sp.getString(KEY_LAST_ACTIVE_TARGET_PKG, defaults.lastActiveTargetPackage).orEmpty(),
            targetPackages = packages,
            instantAdBadges = instantAdBadges,
            adKeywords = adKeywords,
            readyKeywords = readyKeywords,
            skipButtonKeywords = skipButtonKeywords,
            episodeEndKeywords = episodeEndKeywords,
            neverSkipKeywords = neverSkipKeywords,
            appRuleProfiles = AppRuleProfiles.decode(sp.getString(KEY_APP_RULE_PROFILES, null))
        )
    }

    private fun saveSettings(sp: SharedPreferences, s: CheroSettings) {
        sp.edit()
            .putBoolean(KEY_MONITORING_ENABLED, s.monitoringEnabled)
            .putString(KEY_DETECTION_MODE, s.detectionMode.name)
            .putBoolean(KEY_AUTO_SWIPE_NO_COUNTDOWN, s.autoSwipeNoCountdownAds)
            .putBoolean(KEY_TAP_SKIP_BUTTONS, s.tapSkipButtons)
            .putLong(KEY_NO_COUNTDOWN_DELAY_MS, s.noCountdownSwipeDelayMs)
            .putLong(KEY_POST_DELAY_MS, s.postCountdownDelayMs)
            .putLong(KEY_COOLDOWN_MS, s.swipeCooldownMs)
            .putLong(KEY_SWIPE_DURATION_MS, s.swipeDurationMs)
            .putFloat(KEY_SWIPE_START_Y, s.swipeStartYFraction)
            .putFloat(KEY_SWIPE_END_Y, s.swipeEndYFraction)
            .putInt(KEY_FIXED_INTERVAL_SEC, s.fixedIntervalSeconds)
            .putBoolean(KEY_OCR_FALLBACK, s.ocrFallbackEnabled)
            .putBoolean(KEY_KEEP_AWAKE, s.keepScreenAwake)
            .putBoolean(KEY_SOUND_ON_SWIPE, s.soundOnSwipe)
            .putBoolean(KEY_VIBRATE_ON_SWIPE, s.vibrateOnSwipe)
            .putBoolean(KEY_SHOW_PILL, s.showFloatingPill)
            .putBoolean(KEY_ONLY_IN_TARGET, s.onlyShowPillInTargetApp)
            .putBoolean(KEY_DIM_PILL_WATCHING, s.dimPillWhileWatching)
            .putInt(KEY_PILL_OFFSET_X, s.pillOffsetX)
            .putInt(KEY_PILL_OFFSET_Y, s.pillOffsetY)
            .putBoolean(KEY_ALLOW_ANY_APP, s.allowAnyAppForTesting)
            .putBoolean(KEY_AUTO_PAUSE_INTERACTING, s.autoPauseWhileInteracting)
            .putBoolean(KEY_PROXIMITY_WAVE, s.proximityWaveEnabled)
            .putString(KEY_EPISODE_SENSITIVITY, s.episodeSensitivity.name)
            .putBoolean(KEY_EPISODE_VISUAL_BACKUP, s.episodeVisualBackupEnabled)
            .putBoolean(KEY_TAP_NEXT_EPISODE_BUTTONS, s.tapNextEpisodeButtons)
            .putBoolean(KEY_SLEEP_TIMER_LOCKS_SCREEN, s.sleepTimerLocksScreen)
            .putBoolean(KEY_MUTE_VIDEO_ADS, s.muteVideoAds)
            .putString(KEY_APP_ACTION_PROFILES, encodeAppActionProfiles(s.appActionProfiles))
            .putString(KEY_LAST_ACTIVE_TARGET_PKG, s.lastActiveTargetPackage)
            .putStringSet(KEY_TARGET_PACKAGES, s.targetPackages)
            .putString(KEY_INSTANT_AD_BADGES, s.instantAdBadges.joinToString(DELIMITER))
            .putString(KEY_AD_KEYWORDS, s.adKeywords.joinToString(DELIMITER))
            .putString(KEY_READY_KEYWORDS, s.readyKeywords.joinToString(DELIMITER))
            .putString(KEY_SKIP_BUTTON_KEYWORDS, s.skipButtonKeywords.joinToString(DELIMITER))
            .putString(KEY_EPISODE_END_KEYWORDS, s.episodeEndKeywords.joinToString(DELIMITER))
            .putString(KEY_NEVER_SKIP_KEYWORDS, s.neverSkipKeywords.joinToString(DELIMITER))
            .putString(KEY_APP_RULE_PROFILES, AppRuleProfiles.encode(s.appRuleProfiles))
            .apply()
    }

    private fun encodeAppActionProfiles(profiles: Map<String, AppActionProfile>): String {
        if (profiles.isEmpty()) return ""
        return profiles.entries.joinToString("|") { "${it.key}=${it.value.name}" }
    }

    private fun decodeAppActionProfiles(raw: String?): Map<String, AppActionProfile> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, AppActionProfile>()
        for (entry in raw.split("|")) {
            val parts = entry.split("=")
            if (parts.size == 2) {
                val pkg = parts[0].trim()
                val profile = AppActionProfile.entries.firstOrNull { it.name == parts[1].trim() }
                if (pkg.isNotEmpty() && profile != null) {
                    out[pkg] = profile
                }
            }
        }
        return out
    }
}
