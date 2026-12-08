package com.chero.autoswipe.data

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.util.AtomicFile
import com.chero.autoswipe.engine.HandGestureSessionStats
import com.chero.autoswipe.engine.SleepTimerPolicy
import com.chero.autoswipe.engine.TapHeatPoint
import com.chero.autoswipe.engine.VisualTargetRule
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import java.io.File
import java.time.LocalDate
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

object CheroRepository {
    private const val PREFS_NAME = "chero_prefs_v1"
    private const val DELIMITER = "\u001F"
    const val CURRENT_LEGAL_VERSION = 3

    private const val KEY_MONITORING_ENABLED = "monitoring_enabled"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_DYNAMIC_COLOR = "dynamic_color_enabled"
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
    private const val KEY_WAVE_SENSOR_MODE = "wave_sensor_mode"
    private const val KEY_WAVE_DOUBLE_SWIPE_BACK = "wave_double_swipe_back"
    private const val KEY_HARDWARE_KEYS_ENABLED = "hardware_keys_enabled"
    private const val KEY_VOLUME_KEYS_CONTROL = "volume_keys_control_enabled"
    private const val KEY_VOLUME_UP_ACTION = "volume_up_action"
    private const val KEY_VOLUME_DOWN_ACTION = "volume_down_action"
    private const val KEY_EXTERNAL_SWITCHES_ENABLED = "external_switches_enabled"
    private const val KEY_SWITCH_LONG_PRESS_ACTION = "switch_long_press_action"
    private const val KEY_SWITCH_DEBOUNCE_MS = "switch_debounce_ms"
    private const val KEY_SWITCH_BINDINGS = "switch_bindings"
    private const val KEY_HEAD_MOTION_ENABLED = "head_motion_enabled"
    private const val KEY_HEAD_MOTION_SENSITIVITY = "head_motion_sensitivity"
    private const val KEY_HEAD_TURN_RIGHT_ACTION = "head_turn_right_action"
    private const val KEY_HEAD_TURN_LEFT_ACTION = "head_turn_left_action"
    private const val KEY_HEAD_NOD_DOWN_ACTION = "head_nod_down_action"
    private const val KEY_HEAD_TILT_UP_ACTION = "head_tilt_up_action"
    private const val KEY_HAND_GESTURE_ENABLED = "hand_gesture_enabled"
    private const val KEY_HAND_GESTURE_ON_DEMAND_WAKE = "hand_gesture_on_demand_wake"
    private const val KEY_HAND_VOLUME_HOLD_CONTINUOUS = "hand_volume_hold_continuous"
    private const val KEY_HAND_GESTURE_SENSITIVITY = "hand_gesture_sensitivity"
    private const val KEY_HAND_PALM_OPEN_ACTION = "hand_palm_open_action"
    private const val KEY_HAND_PEACE_SIGN_ACTION = "hand_peace_sign_action"
    private const val KEY_HAND_THREE_FINGER_ACTION = "hand_three_finger_action"
    private const val KEY_HAND_CLOSED_PALM_ACTION = "hand_closed_palm_action"
    private const val KEY_HAND_THUMB_UP_ACTION = "hand_thumb_up_action"
    private const val KEY_HAND_THUMB_DOWN_ACTION = "hand_thumb_down_action"
    private const val KEY_HAND_PINCH_OUT_ACTION = "hand_pinch_out_action"
    private const val KEY_HAND_PINCH_IN_ACTION = "hand_pinch_in_action"
    private const val KEY_TREMOR_SAFE_WAVE = "tremor_safe_wave_enabled"
    private const val KEY_ASSISTIVE_TOUCH_DOCK = "assistive_touch_dock_enabled"
    private const val KEY_LOCK_OVERLAY_POSITION = "lock_overlay_position"
    private const val KEY_TREMOR_TOUCH_DEBOUNCE_MS = "tremor_touch_debounce_ms"
    private const val KEY_TREMOR_TOUCH_HOLD_MS = "tremor_touch_hold_ms"
    private const val KEY_EPISODE_SENSITIVITY = "episode_sensitivity"
    private const val KEY_EPISODE_VISUAL_BACKUP = "episode_visual_backup"
    private const val KEY_TAP_NEXT_EPISODE_BUTTONS = "tap_next_episode_buttons"
    private const val KEY_EPISODE_AUTO_SCROLL_WATCH = "episode_auto_scroll_watch"
    private const val KEY_SLEEP_TIMER_LOCKS_SCREEN = "sleep_timer_locks_screen"
    private const val KEY_SLEEP_TIMER_ENDS_AT_MS = "sleep_timer_ends_at_ms"
    private const val KEY_SLEEP_TIMER_PRESET_MINUTES = "sleep_timer_preset_minutes"
    private const val KEY_MUTE_VIDEO_ADS = "mute_video_ads"
    private const val KEY_VISUAL_TARGETING = "visual_targeting_enabled"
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
    private const val KEY_APP_PERMISSIONS_OPENED = "app_permissions_opened"
    private const val KEY_LEGAL_ACCEPTED_VERSION = "legal_accepted_version"
    private const val KEY_LEGAL_ACCEPTED_AT_MS = "legal_accepted_at_ms"

    // Recent activity survives restarts in a small file. It lives in no-backup storage so the
    // activity history is never uploaded with the phone's cloud backup.
    private const val LOG_FILE_NAME = "activity_log_v1.json"
    private const val LOG_SAVE_DELAY_MS = 2_000L

    @Volatile
    private var prefs: SharedPreferences? = null
    @Volatile
    private var appContext: Context? = null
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

    private val _visualTargets = MutableStateFlow<List<VisualTargetRule>>(emptyList())
    val visualTargets: StateFlow<List<VisualTargetRule>> = _visualTargets.asStateFlow()

    private val _customHandPoses = MutableStateFlow<List<CustomHandPose>>(emptyList())
    val customHandPoses: StateFlow<List<CustomHandPose>> = _customHandPoses.asStateFlow()

    /** Recent hand-gesture camera sessions, oldest first (see [HandGestureStatsStore]). */
    private val _handGestureSessions = MutableStateFlow<List<HandGestureSessionStats>>(emptyList())
    val handGestureSessions: StateFlow<List<HandGestureSessionStats>> = _handGestureSessions.asStateFlow()

    private val _tapHeatPoints = MutableStateFlow<List<TapHeatPoint>>(emptyList())
    val tapHeatPoints: StateFlow<List<TapHeatPoint>> = _tapHeatPoints.asStateFlow()

    private val _pendingVisualCapture = MutableStateFlow<PendingVisualCapture?>(null)
    val pendingVisualCapture: StateFlow<PendingVisualCapture?> = _pendingVisualCapture.asStateFlow()

    // Wall-clock time (System.currentTimeMillis) when the sleep timer pauses Chero; 0 = no timer.
    // Persisted so a service restart still honors a running timer.
    private val _sleepTimerEndsAtMs = MutableStateFlow(0L)
    val sleepTimerEndsAtMs: StateFlow<Long> = _sleepTimerEndsAtMs.asStateFlow()

    private val _sleepTimerPresetMinutes = MutableStateFlow<Int?>(null)
    val sleepTimerPresetMinutes: StateFlow<Int?> = _sleepTimerPresetMinutes.asStateFlow()

    private val _neverSkipTeachRequest = MutableStateFlow<NeverSkipTeachRequest?>(null)
    val neverSkipTeachRequest: StateFlow<NeverSkipTeachRequest?> = _neverSkipTeachRequest.asStateFlow()

    private val _hasCompletedOnboarding = MutableStateFlow(false)
    val hasCompletedOnboarding: StateFlow<Boolean> = _hasCompletedOnboarding.asStateFlow()

    private val _hasOpenedAppPermissions = MutableStateFlow(false)
    val hasOpenedAppPermissions: StateFlow<Boolean> = _hasOpenedAppPermissions.asStateFlow()

    private val _hasAcceptedLegalTerms = MutableStateFlow(false)
    val hasAcceptedLegalTerms: StateFlow<Boolean> = _hasAcceptedLegalTerms.asStateFlow()

    /** Policy version the user last accepted; 0 if they never accepted one. */
    private val _acceptedLegalVersion = MutableStateFlow(0)
    val acceptedLegalVersion: StateFlow<Int> = _acceptedLegalVersion.asStateFlow()

    @Volatile
    private var skipMetricsState: SkipMetricsState = SkipMetricsState()

    private val _skipBreakdown = MutableStateFlow(
        SkipMetricsTracker.toSnapshot(SkipMetricsState(), LocalDate.now())
    )
    val skipBreakdown: StateFlow<SkipBreakdownSnapshot> = _skipBreakdown.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        appContext = context.applicationContext
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        _settings.value = loadSettings(sp)
        _sleepTimerEndsAtMs.value = sp.getLong(KEY_SLEEP_TIMER_ENDS_AT_MS, 0L).coerceAtLeast(0L)
        val savedPreset = sp.getInt(KEY_SLEEP_TIMER_PRESET_MINUTES, 0)
        _sleepTimerPresetMinutes.value = savedPreset.takeIf { it > 0 && _sleepTimerEndsAtMs.value > 0L }
        _hasCompletedOnboarding.value = sp.getBoolean(KEY_ONBOARDING_COMPLETED, false)
        _hasOpenedAppPermissions.value = sp.getBoolean(KEY_APP_PERMISSIONS_OPENED, false)
        _acceptedLegalVersion.value = sp.getInt(KEY_LEGAL_ACCEPTED_VERSION, 0)
        _hasAcceptedLegalTerms.value = _acceptedLegalVersion.value >= CURRENT_LEGAL_VERSION
        val (todayCount, totalCount) = loadSwipeCounts(sp)
        val today = LocalDate.now()
        val loadedMetrics = SkipMetricsTracker.deserialize(sp.getString(KEY_SKIP_METRICS, null))
        skipMetricsState = SkipMetricsTracker.seedTodayIfMissing(loadedMetrics, today, todayCount)
        _skipBreakdown.value = SkipMetricsTracker.toSnapshot(skipMetricsState, today)
        _runtimeState.update {
            it.copy(swipesToday = todayCount, totalSwipes = totalCount)
        }
        _visualTargets.value = VisualTargetStore.loadTargets(context.applicationContext)
        _tapHeatPoints.value = VisualTargetStore.loadTapHeatPoints(context.applicationContext)
        _customHandPoses.value = CustomHandPoseStore.loadPoses(context.applicationContext)
        _handGestureSessions.value = HandGestureStatsStore.load(context.applicationContext, System.currentTimeMillis())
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

    fun markAppPermissionsOpened() {
        if (_hasOpenedAppPermissions.value) return
        _hasOpenedAppPermissions.value = true
        prefs?.edit()?.putBoolean(KEY_APP_PERMISSIONS_OPENED, true)?.apply()
    }

    fun markLegalTermsAccepted() {
        _acceptedLegalVersion.value = CURRENT_LEGAL_VERSION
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

    fun addCustomHandPose(pose: CustomHandPose) {
        val updated = (_customHandPoses.value.filterNot { it.id == pose.id } + pose)
            .takeLast(CustomHandPoseStore.MAX_POSES)
        _customHandPoses.value = updated
        appContext?.let { CustomHandPoseStore.savePoses(it, updated) }
        appendLog("Saved custom hand pose '${pose.name}' -> ${pose.action.shortLabel}")
    }

    fun updateCustomHandPoseAction(id: String, action: SwitchAction) {
        val updated = _customHandPoses.value.map { pose ->
            if (pose.id == id) pose.copy(action = action) else pose
        }
        _customHandPoses.value = updated
        appContext?.let { CustomHandPoseStore.savePoses(it, updated) }
    }

    fun removeCustomHandPose(id: String): CustomHandPose? {
        val removed = _customHandPoses.value.firstOrNull { it.id == id } ?: return null
        val updated = _customHandPoses.value.filterNot { it.id == id }
        _customHandPoses.value = updated
        appContext?.let { CustomHandPoseStore.savePoses(it, updated) }
        return removed
    }

    fun restoreCustomHandPose(pose: CustomHandPose) {
        addCustomHandPose(pose)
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
        setSleepTimerEndsAt(endsAt, minutes)
        appendLog("Sleep timer set: Chero pauses in ${SleepTimerPolicy.presetLabel(minutes)}")
    }

    fun cancelSleepTimer(log: Boolean = true) {
        if (_sleepTimerEndsAtMs.value == 0L) return
        setSleepTimerEndsAt(0L, null)
        if (log) appendLog("Sleep timer cancelled")
    }

    private fun setSleepTimerEndsAt(endsAtMs: Long, presetMinutes: Int?) {
        _sleepTimerEndsAtMs.value = endsAtMs
        _sleepTimerPresetMinutes.value = if (endsAtMs > 0L) presetMinutes else null
        prefs?.edit()
            ?.putLong(KEY_SLEEP_TIMER_ENDS_AT_MS, endsAtMs)
            ?.putInt(KEY_SLEEP_TIMER_PRESET_MINUTES, if (endsAtMs > 0L) (presetMinutes ?: 0) else 0)
            ?.apply()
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

    fun addVisualTarget(rule: VisualTargetRule, sourceBitmap: Bitmap? = null) {
        val ctx = appContext
        if (ctx != null && sourceBitmap != null) {
            VisualTargetStore.savePreviewCrop(
                context = ctx,
                targetId = rule.id,
                sourceBitmap = sourceBitmap,
                centerXFrac = rule.centerXFrac,
                centerYFrac = rule.centerYFrac,
                boxWidthFrac = rule.boxWidthFrac,
                boxHeightFrac = rule.boxHeightFrac
            )
        }
        val updated = (listOf(rule) + _visualTargets.value.filterNot { it.id == rule.id }).take(24)
        _visualTargets.value = updated
        if (ctx != null) {
            VisualTargetStore.saveTargets(ctx, updated)
        }
        val scope = rule.packageName?.substringAfterLast('.') ?: "all apps"
        appendLog("Saved visual target \"${rule.label}\" (${rule.action.shortLabel}, $scope)")
    }

    fun removeVisualTarget(targetId: String) {
        val updated = _visualTargets.value.filterNot { it.id == targetId }
        _visualTargets.value = updated
        appContext?.let { ctx ->
            VisualTargetStore.saveTargets(ctx, updated)
            VisualTargetStore.deletePreview(ctx, targetId)
        }
    }

    fun restoreVisualTarget(rule: VisualTargetRule, previewBitmap: Bitmap? = null) {
        val ctx = appContext
        if (ctx != null && previewBitmap != null && !previewBitmap.isRecycled) {
            VisualTargetStore.savePreviewCrop(
                context = ctx,
                targetId = rule.id,
                sourceBitmap = previewBitmap,
                centerXFrac = 0.5f,
                centerYFrac = 0.5f,
                boxWidthFrac = 1f,
                boxHeightFrac = 1f
            )
        }
        val updated = (listOf(rule) + _visualTargets.value.filterNot { it.id == rule.id }).take(24)
        _visualTargets.value = updated
        ctx?.let { VisualTargetStore.saveTargets(it, updated) }
    }

    fun recordVisualTargetHit(targetId: String) {
        var changed = false
        val updated = _visualTargets.value.map { rule ->
            if (rule.id == targetId) {
                changed = true
                rule.copy(hitCount = rule.hitCount + 1)
            } else rule
        }
        if (changed) {
            _visualTargets.value = updated
            appContext?.let { VisualTargetStore.saveTargets(it, updated) }
        }
    }

    fun recordTapHeatPoint(packageName: String, xFrac: Float, yFrac: Float) {
        val point = TapHeatPoint(
            packageName = packageName,
            xFrac = xFrac.coerceIn(0f, 1f),
            yFrac = yFrac.coerceIn(0f, 1f),
            timestampMs = System.currentTimeMillis()
        )
        val updated = (_tapHeatPoints.value + point).takeLast(VisualTargetStore.MAX_HEAT_POINTS)
        _tapHeatPoints.value = updated
        appContext?.let { VisualTargetStore.saveTapHeatPoints(it, updated) }
    }

    fun clearTapHeatPoints() {
        _tapHeatPoints.value = emptyList()
        appContext?.let { VisualTargetStore.saveTapHeatPoints(it, emptyList()) }
    }

    fun restoreTapHeatPoints(points: List<TapHeatPoint>) {
        if (points.isEmpty()) return
        val updated = (points + _tapHeatPoints.value)
            .distinctBy { "${it.packageName}|${it.timestampMs}|${it.xFrac}|${it.yFrac}" }
            .takeLast(VisualTargetStore.MAX_HEAT_POINTS)
        _tapHeatPoints.value = updated
        appContext?.let { VisualTargetStore.saveTapHeatPoints(it, updated) }
    }

    fun recordHandGestureSession(stats: HandGestureSessionStats) {
        val updated = _handGestureSessions.updateAndGet { current ->
            HandGestureStatsStore.prune(current + stats, System.currentTimeMillis())
        }
        saveHandGestureSessions(updated)
    }

    fun clearHandGestureSessions() {
        _handGestureSessions.value = emptyList()
        saveHandGestureSessions(emptyList())
    }

    fun restoreHandGestureSessions(sessions: List<HandGestureSessionStats>) {
        if (sessions.isEmpty()) return
        val updated = _handGestureSessions.updateAndGet { current ->
            HandGestureStatsStore.prune((sessions + current).distinct(), System.currentTimeMillis())
        }
        saveHandGestureSessions(updated)
    }

    /** Called when a camera session ends, often on the main thread, so the file write runs elsewhere. */
    private fun saveHandGestureSessions(sessions: List<HandGestureSessionStats>) {
        val ctx = appContext ?: return
        try {
            logWriter.execute { HandGestureStatsStore.save(ctx, sessions) }
        } catch (_: Throwable) {
        }
    }

    fun setPendingVisualCapture(capture: PendingVisualCapture?) {
        _pendingVisualCapture.value = capture
    }

    fun clearPendingVisualCapture() {
        _pendingVisualCapture.value = null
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
            // Ads only -> Ads + Ep -> Ads + Ep + Shorts -> Ads only
            nextMode = current.detectionMode.nextAutoNextMode()
            current.copy(detectionMode = nextMode)
        }
        return nextMode
    }

    fun updateRuntimeState(transform: (CheroRuntimeState) -> CheroRuntimeState) {
        _runtimeState.update(transform)
        if (_runtimeState.value.serviceConnected && !_hasOpenedAppPermissions.value) {
            markAppPermissionsOpened()
        }
    }

    fun recordSwipe(
        reason: String,
        triggerType: SkipTriggerType = SkipTriggerType.COUNTDOWN,
        isReverse: Boolean = false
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
        val actionVerb = when {
            triggerType == SkipTriggerType.SKIP_BUTTON -> "Tapped skip"
            triggerType == SkipTriggerType.VISUAL_TARGET -> "Visual match"
            triggerType == SkipTriggerType.EPISODE_END -> "Next episode"
            isReverse -> "Swiped down"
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

    fun restoreLogs(entries: List<CheroLogEntry>) {
        if (entries.isEmpty()) return
        _logs.update { current ->
            (current + entries)
                .distinctBy { it.id }
                .sortedByDescending { it.timestampMs }
                .take(ActivityLogCodec.MAX_ENTRIES)
        }
        scheduleLogSave(delayMs = 0L)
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

        val waveSensorMode = runCatching {
            val raw = sp.getString(KEY_WAVE_SENSOR_MODE, defaults.waveSensorMode.name)
            WaveSensorMode.valueOf(raw ?: defaults.waveSensorMode.name)
        }.getOrDefault(defaults.waveSensorMode)

        val themeMode = runCatching {
            val raw = sp.getString(KEY_THEME_MODE, defaults.themeMode.name)
            AppThemeMode.valueOf(raw ?: defaults.themeMode.name)
        }.getOrDefault(defaults.themeMode)

        val volumeUpAction = parseSwitchAction(sp.getString(KEY_VOLUME_UP_ACTION, null), defaults.volumeUpAction)
        val volumeDownAction = parseSwitchAction(sp.getString(KEY_VOLUME_DOWN_ACTION, null), defaults.volumeDownAction)
        val switchLongPressAction = parseSwitchAction(
            sp.getString(KEY_SWITCH_LONG_PRESS_ACTION, null),
            defaults.switchLongPressAction
        )
        val switchBindings = if (sp.contains(KEY_SWITCH_BINDINGS)) {
            decodeSwitchBindings(sp.getString(KEY_SWITCH_BINDINGS, null))
        } else {
            defaults.switchBindings
        }
        val headMotionSensitivity = runCatching {
            val raw = sp.getString(KEY_HEAD_MOTION_SENSITIVITY, defaults.headMotionSensitivity.name)
            HeadMotionSensitivity.valueOf(raw ?: defaults.headMotionSensitivity.name)
        }.getOrDefault(defaults.headMotionSensitivity)
        val headTurnRightAction = parseSwitchAction(
            sp.getString(KEY_HEAD_TURN_RIGHT_ACTION, null),
            defaults.headTurnRightAction
        )
        val headTurnLeftAction = parseSwitchAction(
            sp.getString(KEY_HEAD_TURN_LEFT_ACTION, null),
            defaults.headTurnLeftAction
        )
        val headNodDownAction = parseSwitchAction(
            sp.getString(KEY_HEAD_NOD_DOWN_ACTION, null),
            defaults.headNodDownAction
        )
        val headTiltUpAction = parseSwitchAction(
            sp.getString(KEY_HEAD_TILT_UP_ACTION, null),
            defaults.headTiltUpAction
        )
        val handGestureSensitivity = runCatching {
            val raw = sp.getString(KEY_HAND_GESTURE_SENSITIVITY, defaults.handGestureSensitivity.name)
            HandGestureSensitivity.valueOf(raw ?: defaults.handGestureSensitivity.name)
        }.getOrDefault(defaults.handGestureSensitivity)
        val handPalmOpenAction = parseSwitchAction(
            sp.getString(KEY_HAND_PALM_OPEN_ACTION, null),
            defaults.handPalmOpenAction
        )
        val handPeaceSignAction = parseSwitchAction(
            sp.getString(KEY_HAND_PEACE_SIGN_ACTION, null),
            defaults.handPeaceSignAction
        )
        val handThreeFingerAction = parseSwitchAction(
            sp.getString(KEY_HAND_THREE_FINGER_ACTION, null),
            defaults.handThreeFingerAction
        )
        val handClosedPalmAction = parseSwitchAction(
            sp.getString(KEY_HAND_CLOSED_PALM_ACTION, null),
            defaults.handClosedPalmAction
        )
        val handThumbUpAction = parseSwitchAction(
            sp.getString(KEY_HAND_THUMB_UP_ACTION, null),
            defaults.handThumbUpAction
        )
        val handThumbDownAction = parseSwitchAction(
            sp.getString(KEY_HAND_THUMB_DOWN_ACTION, null),
            defaults.handThumbDownAction
        )
        val handPinchOutAction = parseSwitchAction(
            sp.getString(KEY_HAND_PINCH_OUT_ACTION, null),
            defaults.handPinchOutAction
        )
        val handPinchInAction = parseSwitchAction(
            sp.getString(KEY_HAND_PINCH_IN_ACTION, null),
            defaults.handPinchInAction
        )

        return CheroSettings(
            monitoringEnabled = sp.getBoolean(KEY_MONITORING_ENABLED, defaults.monitoringEnabled),
            themeMode = themeMode,
            dynamicColorEnabled = sp.getBoolean(KEY_DYNAMIC_COLOR, defaults.dynamicColorEnabled),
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
            waveSensorMode = waveSensorMode,
            waveDoubleSwipeBackEnabled = sp.getBoolean(KEY_WAVE_DOUBLE_SWIPE_BACK, defaults.waveDoubleSwipeBackEnabled),
            hardwareKeysEnabled = sp.getBoolean(KEY_HARDWARE_KEYS_ENABLED, defaults.hardwareKeysEnabled),
            volumeKeysControlEnabled = sp.getBoolean(KEY_VOLUME_KEYS_CONTROL, defaults.volumeKeysControlEnabled),
            volumeUpAction = volumeUpAction,
            volumeDownAction = volumeDownAction,
            externalSwitchesEnabled = sp.getBoolean(KEY_EXTERNAL_SWITCHES_ENABLED, defaults.externalSwitchesEnabled),
            switchLongPressAction = switchLongPressAction,
            switchDebounceMs = sp.getLong(KEY_SWITCH_DEBOUNCE_MS, defaults.switchDebounceMs).coerceIn(100L, 2000L),
            switchBindings = switchBindings,
            headMotionEnabled = sp.getBoolean(KEY_HEAD_MOTION_ENABLED, defaults.headMotionEnabled),
            headMotionSensitivity = headMotionSensitivity,
            headTurnRightAction = headTurnRightAction,
            headTurnLeftAction = headTurnLeftAction,
            headNodDownAction = headNodDownAction,
            headTiltUpAction = headTiltUpAction,
            handGestureEnabled = sp.getBoolean(KEY_HAND_GESTURE_ENABLED, defaults.handGestureEnabled),
            handGestureOnDemandWake = sp.getBoolean(KEY_HAND_GESTURE_ON_DEMAND_WAKE, defaults.handGestureOnDemandWake),
            handVolumeHoldContinuous = sp.getBoolean(KEY_HAND_VOLUME_HOLD_CONTINUOUS, defaults.handVolumeHoldContinuous),
            handGestureSensitivity = handGestureSensitivity,
            handPalmOpenAction = handPalmOpenAction,
            handPeaceSignAction = handPeaceSignAction,
            handThreeFingerAction = handThreeFingerAction,
            handClosedPalmAction = handClosedPalmAction,
            handThumbUpAction = handThumbUpAction,
            handThumbDownAction = handThumbDownAction,
            handPinchOutAction = handPinchOutAction,
            handPinchInAction = handPinchInAction,
            tremorSafeWaveEnabled = sp.getBoolean(KEY_TREMOR_SAFE_WAVE, defaults.tremorSafeWaveEnabled),
            assistiveTouchDockEnabled = sp.getBoolean(KEY_ASSISTIVE_TOUCH_DOCK, defaults.assistiveTouchDockEnabled),
            lockOverlayPosition = sp.getBoolean(KEY_LOCK_OVERLAY_POSITION, defaults.lockOverlayPosition),
            tremorTouchDebounceMs = sp.getLong(KEY_TREMOR_TOUCH_DEBOUNCE_MS, defaults.tremorTouchDebounceMs).coerceIn(0L, 2000L),
            tremorTouchHoldMs = sp.getLong(KEY_TREMOR_TOUCH_HOLD_MS, defaults.tremorTouchHoldMs).coerceIn(0L, 1000L),
            episodeSensitivity = sensitivity,
            episodeVisualBackupEnabled = sp.getBoolean(KEY_EPISODE_VISUAL_BACKUP, defaults.episodeVisualBackupEnabled),
            tapNextEpisodeButtons = sp.getBoolean(KEY_TAP_NEXT_EPISODE_BUTTONS, defaults.tapNextEpisodeButtons),
            episodeAutoScrollWatch = sp.getBoolean(KEY_EPISODE_AUTO_SCROLL_WATCH, defaults.episodeAutoScrollWatch),
            sleepTimerLocksScreen = sp.getBoolean(KEY_SLEEP_TIMER_LOCKS_SCREEN, defaults.sleepTimerLocksScreen),
            muteVideoAds = sp.getBoolean(KEY_MUTE_VIDEO_ADS, defaults.muteVideoAds),
            visualTargetingEnabled = sp.getBoolean(KEY_VISUAL_TARGETING, defaults.visualTargetingEnabled),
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
            .putString(KEY_THEME_MODE, s.themeMode.name)
            .putBoolean(KEY_DYNAMIC_COLOR, s.dynamicColorEnabled)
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
            .putString(KEY_WAVE_SENSOR_MODE, s.waveSensorMode.name)
            .putBoolean(KEY_WAVE_DOUBLE_SWIPE_BACK, s.waveDoubleSwipeBackEnabled)
            .putBoolean(KEY_HARDWARE_KEYS_ENABLED, s.hardwareKeysEnabled)
            .putBoolean(KEY_VOLUME_KEYS_CONTROL, s.volumeKeysControlEnabled)
            .putString(KEY_VOLUME_UP_ACTION, s.volumeUpAction.name)
            .putString(KEY_VOLUME_DOWN_ACTION, s.volumeDownAction.name)
            .putBoolean(KEY_EXTERNAL_SWITCHES_ENABLED, s.externalSwitchesEnabled)
            .putString(KEY_SWITCH_LONG_PRESS_ACTION, s.switchLongPressAction.name)
            .putLong(KEY_SWITCH_DEBOUNCE_MS, s.switchDebounceMs)
            .putString(KEY_SWITCH_BINDINGS, encodeSwitchBindings(s.switchBindings))
            .putBoolean(KEY_HEAD_MOTION_ENABLED, s.headMotionEnabled)
            .putString(KEY_HEAD_MOTION_SENSITIVITY, s.headMotionSensitivity.name)
            .putString(KEY_HEAD_TURN_RIGHT_ACTION, s.headTurnRightAction.name)
            .putString(KEY_HEAD_TURN_LEFT_ACTION, s.headTurnLeftAction.name)
            .putString(KEY_HEAD_NOD_DOWN_ACTION, s.headNodDownAction.name)
            .putString(KEY_HEAD_TILT_UP_ACTION, s.headTiltUpAction.name)
            .putBoolean(KEY_HAND_GESTURE_ENABLED, s.handGestureEnabled)
            .putBoolean(KEY_HAND_GESTURE_ON_DEMAND_WAKE, s.handGestureOnDemandWake)
            .putBoolean(KEY_HAND_VOLUME_HOLD_CONTINUOUS, s.handVolumeHoldContinuous)
            .putString(KEY_HAND_GESTURE_SENSITIVITY, s.handGestureSensitivity.name)
            .putString(KEY_HAND_PALM_OPEN_ACTION, s.handPalmOpenAction.name)
            .putString(KEY_HAND_PEACE_SIGN_ACTION, s.handPeaceSignAction.name)
            .putString(KEY_HAND_THREE_FINGER_ACTION, s.handThreeFingerAction.name)
            .putString(KEY_HAND_CLOSED_PALM_ACTION, s.handClosedPalmAction.name)
            .putString(KEY_HAND_THUMB_UP_ACTION, s.handThumbUpAction.name)
            .putString(KEY_HAND_THUMB_DOWN_ACTION, s.handThumbDownAction.name)
            .putString(KEY_HAND_PINCH_OUT_ACTION, s.handPinchOutAction.name)
            .putString(KEY_HAND_PINCH_IN_ACTION, s.handPinchInAction.name)
            .putBoolean(KEY_TREMOR_SAFE_WAVE, s.tremorSafeWaveEnabled)
            .putBoolean(KEY_ASSISTIVE_TOUCH_DOCK, s.assistiveTouchDockEnabled)
            .putBoolean(KEY_LOCK_OVERLAY_POSITION, s.lockOverlayPosition)
            .putLong(KEY_TREMOR_TOUCH_DEBOUNCE_MS, s.tremorTouchDebounceMs)
            .putLong(KEY_TREMOR_TOUCH_HOLD_MS, s.tremorTouchHoldMs)
            .putString(KEY_EPISODE_SENSITIVITY, s.episodeSensitivity.name)
            .putBoolean(KEY_EPISODE_VISUAL_BACKUP, s.episodeVisualBackupEnabled)
            .putBoolean(KEY_TAP_NEXT_EPISODE_BUTTONS, s.tapNextEpisodeButtons)
            .putBoolean(KEY_EPISODE_AUTO_SCROLL_WATCH, s.episodeAutoScrollWatch)
            .putBoolean(KEY_SLEEP_TIMER_LOCKS_SCREEN, s.sleepTimerLocksScreen)
            .putBoolean(KEY_MUTE_VIDEO_ADS, s.muteVideoAds)
            .putBoolean(KEY_VISUAL_TARGETING, s.visualTargetingEnabled)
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

    private fun parseSwitchAction(raw: String?, fallback: SwitchAction): SwitchAction {
        if (raw.isNullOrBlank()) return fallback
        return SwitchAction.entries.firstOrNull { it.name == raw } ?: fallback
    }

    private fun encodeSwitchBindings(bindings: Map<Int, SwitchAction>): String {
        if (bindings.isEmpty()) return ""
        return bindings.entries
            .filter { !HardwareKeyLabels.isReservedKey(it.key) && !HardwareKeyLabels.isVolumeKey(it.key) }
            .joinToString("|") { "${it.key}=${it.value.name}" }
    }

    private fun decodeSwitchBindings(raw: String?): Map<Int, SwitchAction> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<Int, SwitchAction>()
        for (entry in raw.split("|")) {
            val parts = entry.split("=")
            if (parts.size == 2) {
                val keyCode = parts[0].trim().toIntOrNull()
                val action = SwitchAction.entries.firstOrNull { it.name == parts[1].trim() }
                if (keyCode != null &&
                    keyCode > 0 &&
                    action != null &&
                    !HardwareKeyLabels.isReservedKey(keyCode) &&
                    !HardwareKeyLabels.isVolumeKey(keyCode)
                ) {
                    out[keyCode] = action
                }
            }
        }
        return out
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
