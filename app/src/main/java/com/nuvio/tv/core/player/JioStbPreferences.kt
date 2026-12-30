package com.nuvio.tv.core.player

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

enum class StreamSelectionProfile(val id: String, val label: String, val description: String) {
    BEST_4K_HDR10(
        id = "best_4k_hdr10",
        label = "4K HDR10 Best",
        description = "4K Blu-ray Encode & WEB-DL HDR10 first, then 4K Remux & 1080p"
    ),
    DATA_SAVER_4K(
        id = "data_saver_4k",
        label = "Data Saver 4K (<= 25 GB)",
        description = "4K HDR10 encodes capped at 25 GB to protect monthly FUP"
    ),
    BEST_1080P(
        id = "best_1080p",
        label = "1080p Best",
        description = "Best 1080p Blu-ray / WEB-DL streams for fastest start & low data"
    );

    fun next(): StreamSelectionProfile = when (this) {
        BEST_4K_HDR10 -> DATA_SAVER_4K
        DATA_SAVER_4K -> BEST_1080P
        BEST_1080P -> BEST_4K_HDR10
    }

    companion object {
        fun fromId(raw: String?): StreamSelectionProfile =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: BEST_4K_HDR10
    }
}

enum class VisualEnhancerMode(val id: String, val label: String, val description: String) {
    ORIGINAL(
        id = "original",
        label = "Original",
        description = "Untouched native stream picture"
    ),
    VIVID(
        id = "vivid",
        label = "Vivid",
        description = "Higher APL lumen boost & punchy highlights for ambient rooms"
    ),
    CINEMA(
        id = "cinema",
        label = "Cinema",
        description = "XGIMI Elfin Flip HDR10 shadow toe-lift & specular balance"
    ),
    SHARP(
        id = "sharp",
        label = "Sharp",
        description = "Crisp cool-balanced micro-contrast & clarity"
    ),
    SDR_DIMMER(
        id = "sdr_dimmer",
        label = "SDR Dimmer",
        description = "Soft ~20% brightness reduction for comfortable SDR viewing on boosted HDR projectors"
    );

    fun next(): VisualEnhancerMode = when (this) {
        ORIGINAL -> VIVID
        VIVID -> CINEMA
        CINEMA -> SHARP
        SHARP -> SDR_DIMMER
        SDR_DIMMER -> ORIGINAL
    }

    companion object {
        fun fromId(raw: String?): VisualEnhancerMode =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: ORIGINAL
    }
}

/**
 * Persistent preferences for Jio STB + XGIMI Elfin Flip projector optimizations:
 * Phase 1: Stream Brain profile, Airtel FUP Guard file-size cap, Fast 500ms Playback Start,
 *          Speculative Stream Prefetch, and Session Dead-Link Blacklist.
 * Phase 2: Visual Enhancer (Original/Vivid/Cinema/Sharp), Dark-Scene Gamma Lift,
 *          Minimal Stats Pill, and Projector Color-Calm UI.
 */
object JioStbPreferences {
    private const val PREFS_NAME = "nuvio_cinema_jio_stb_prefs"
    private const val KEY_STREAM_PROFILE = "stream_selection_profile"
    private const val KEY_MAX_SIZE_GB = "max_autoplay_file_size_gb"
    private const val KEY_DEAD_LINK_AUTO_SKIP = "dead_link_auto_skip"
    private const val KEY_FAST_PLAYBACK_START = "fast_playback_start_enabled"
    private const val KEY_PREFETCH_ON_OPEN = "prefetch_on_open_enabled"
    private const val KEY_VISUAL_ENHANCER_MODE = "visual_enhancer_mode"
    private const val KEY_DARK_SCENE_LIFT = "dark_scene_lift_enabled"
    private const val KEY_MINIMAL_STATS_PILL = "minimal_stats_pill_enabled"
    private const val KEY_PROJECTOR_COLOR_CALM = "projector_color_calm_enabled"
    private const val KEY_CUSTOM_BACKDROPS = "custom_detail_backdrops_json"
    private const val KEY_AUTO_SDR_DIMMER = "auto_sdr_dimmer_enabled"
    private const val KEY_AUTO_HDR_DARK_LIFT = "auto_hdr_dark_lift_enabled"
    private const val KEY_STARTUP_WARMUP_BUDGET = "startup_warmup_budget_enabled"

    /** Allowed FUP Guard presets in GB (0 = No Limit). */
    val FUP_CAP_OPTIONS_GB: List<Int> = listOf(0, 35, 25, 15)

    @Volatile
    private var initialized = false

    private val _streamProfile = MutableStateFlow(StreamSelectionProfile.BEST_4K_HDR10)
    val streamProfile: StateFlow<StreamSelectionProfile> = _streamProfile.asStateFlow()

    private val _maxAutoPlayFileSizeGb = MutableStateFlow(0)
    val maxAutoPlayFileSizeGb: StateFlow<Int> = _maxAutoPlayFileSizeGb.asStateFlow()

    private val _deadLinkAutoSkipEnabled = MutableStateFlow(true)
    val deadLinkAutoSkipEnabled: StateFlow<Boolean> = _deadLinkAutoSkipEnabled.asStateFlow()

    private val _fastPlaybackStartEnabled = MutableStateFlow(true)
    val fastPlaybackStartEnabled: StateFlow<Boolean> = _fastPlaybackStartEnabled.asStateFlow()

    private val _prefetchOnOpenEnabled = MutableStateFlow(true)
    val prefetchOnOpenEnabled: StateFlow<Boolean> = _prefetchOnOpenEnabled.asStateFlow()

    private val _visualEnhancerMode = MutableStateFlow(VisualEnhancerMode.ORIGINAL)
    val visualEnhancerMode: StateFlow<VisualEnhancerMode> = _visualEnhancerMode.asStateFlow()

    private val _darkSceneLiftEnabled = MutableStateFlow(false)
    val darkSceneLiftEnabled: StateFlow<Boolean> = _darkSceneLiftEnabled.asStateFlow()

    private val _minimalStatsPillEnabled = MutableStateFlow(true)
    val minimalStatsPillEnabled: StateFlow<Boolean> = _minimalStatsPillEnabled.asStateFlow()

    private val _projectorColorCalmEnabled = MutableStateFlow(false)
    val projectorColorCalmEnabled: StateFlow<Boolean> = _projectorColorCalmEnabled.asStateFlow()

    private val _autoSdrDimmerEnabled = MutableStateFlow(false)
    val autoSdrDimmerEnabled: StateFlow<Boolean> = _autoSdrDimmerEnabled.asStateFlow()

    private val _autoHdrDarkLiftEnabled = MutableStateFlow(true)
    val autoHdrDarkLiftEnabled: StateFlow<Boolean> = _autoHdrDarkLiftEnabled.asStateFlow()

    private val _startupWarmupBudgetEnabled = MutableStateFlow(true)
    val startupWarmupBudgetEnabled: StateFlow<Boolean> = _startupWarmupBudgetEnabled.asStateFlow()

    /** Direct session toggle for the Minimal Stats Pill / HUD (bypasses hidden Network/Advanced gate). */
    private val _statsHudActive = MutableStateFlow(false)
    val statsHudActive: StateFlow<Boolean> = _statsHudActive.asStateFlow()

    /** Custom per-title backdrops chosen via Detail -> Options -> Change Backdrop. */
    private val _customBackdrops = MutableStateFlow<Map<String, String>>(emptyMap())
    val customBackdrops: StateFlow<Map<String, String>> = _customBackdrops.asStateFlow()

    /** Session-scoped blacklist of dead/failed stream URLs or hashes so auto-skip never retries them. */
    private val sessionBlacklistedUrls = ConcurrentHashMap.newKeySet<String>()

    fun ensureLoaded(context: Context) {
        if (initialized) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _streamProfile.value = StreamSelectionProfile.fromId(prefs.getString(KEY_STREAM_PROFILE, null))
        _maxAutoPlayFileSizeGb.value = prefs.getInt(KEY_MAX_SIZE_GB, 0).coerceAtLeast(0)
        _deadLinkAutoSkipEnabled.value = prefs.getBoolean(KEY_DEAD_LINK_AUTO_SKIP, true)
        _fastPlaybackStartEnabled.value = prefs.getBoolean(KEY_FAST_PLAYBACK_START, true)
        _prefetchOnOpenEnabled.value = prefs.getBoolean(KEY_PREFETCH_ON_OPEN, true)
        _visualEnhancerMode.value = VisualEnhancerMode.fromId(prefs.getString(KEY_VISUAL_ENHANCER_MODE, null))
        _darkSceneLiftEnabled.value = prefs.getBoolean(KEY_DARK_SCENE_LIFT, false)
        _minimalStatsPillEnabled.value = prefs.getBoolean(KEY_MINIMAL_STATS_PILL, true)
        _projectorColorCalmEnabled.value = prefs.getBoolean(KEY_PROJECTOR_COLOR_CALM, false)
        _autoSdrDimmerEnabled.value = prefs.getBoolean(KEY_AUTO_SDR_DIMMER, false)
        _autoHdrDarkLiftEnabled.value = prefs.getBoolean(KEY_AUTO_HDR_DARK_LIFT, true)
        _startupWarmupBudgetEnabled.value = prefs.getBoolean(KEY_STARTUP_WARMUP_BUDGET, true)
        val rawBackdrops = prefs.getString(KEY_CUSTOM_BACKDROPS, null)
        if (!rawBackdrops.isNullOrBlank()) {
            runCatching {
                val obj = org.json.JSONObject(rawBackdrops)
                val map = LinkedHashMap<String, String>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optString(k)
                    if (k.isNotBlank() && v.isNotBlank()) map[k] = v
                }
                _customBackdrops.value = map
            }
        }
        initialized = true
    }

    fun setStreamProfile(context: Context, profile: StreamSelectionProfile) {
        initialized = true
        _streamProfile.value = profile
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_STREAM_PROFILE, profile.id)
            .apply()
    }

    fun cycleStreamProfile(context: Context) {
        setStreamProfile(context, _streamProfile.value.next())
    }

    fun setMaxAutoPlayFileSizeGb(context: Context, maxGb: Int) {
        initialized = true
        val clamped = maxGb.coerceAtLeast(0)
        _maxAutoPlayFileSizeGb.value = clamped
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_MAX_SIZE_GB, clamped)
            .apply()
    }

    fun cycleMaxAutoPlayFileSizeGb(context: Context) {
        val current = _maxAutoPlayFileSizeGb.value
        val idx = FUP_CAP_OPTIONS_GB.indexOf(current)
        val next = FUP_CAP_OPTIONS_GB[(idx + 1) % FUP_CAP_OPTIONS_GB.size]
        setMaxAutoPlayFileSizeGb(context, next)
    }

    fun formatFupCapLabel(maxGb: Int): String = if (maxGb <= 0) "No Limit" else "$maxGb GB"

    /** Effective file-size cap in GB taking both explicit FUP Guard and Data Saver 4K profile into account. */
    fun effectiveMaxFileSizeGb(): Int {
        val explicit = _maxAutoPlayFileSizeGb.value
        val profileCap = if (_streamProfile.value == StreamSelectionProfile.DATA_SAVER_4K) 25 else 0
        return when {
            explicit > 0 && profileCap > 0 -> minOf(explicit, profileCap)
            explicit > 0 -> explicit
            else -> profileCap
        }
    }

    fun setDeadLinkAutoSkipEnabled(context: Context, enabled: Boolean) {
        initialized = true
        _deadLinkAutoSkipEnabled.value = enabled
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DEAD_LINK_AUTO_SKIP, enabled)
            .apply()
    }

    fun setFastPlaybackStartEnabled(context: Context, enabled: Boolean) {
        initialized = true
        _fastPlaybackStartEnabled.value = enabled
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_FAST_PLAYBACK_START, enabled)
            .apply()
    }

    fun setPrefetchOnOpenEnabled(context: Context, enabled: Boolean) {
        initialized = true
        _prefetchOnOpenEnabled.value = enabled
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_PREFETCH_ON_OPEN, enabled)
            .apply()
    }

    fun setVisualEnhancerMode(context: Context, mode: VisualEnhancerMode) {
        initialized = true
        _visualEnhancerMode.value = mode
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_VISUAL_ENHANCER_MODE, mode.id)
            .apply()
    }

    fun cycleVisualEnhancerMode(context: Context) {
        setVisualEnhancerMode(context, _visualEnhancerMode.value.next())
    }

    fun setDarkSceneLiftEnabled(context: Context, enabled: Boolean) {
        initialized = true
        _darkSceneLiftEnabled.value = enabled
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DARK_SCENE_LIFT, enabled)
            .apply()
    }

    fun setMinimalStatsPillEnabled(context: Context, enabled: Boolean) {
        initialized = true
        _minimalStatsPillEnabled.value = enabled
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_MINIMAL_STATS_PILL, enabled)
            .apply()
    }

    fun setAutoHdrDarkLiftEnabled(context: Context, enabled: Boolean) {
        _autoHdrDarkLiftEnabled.value = enabled
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_HDR_DARK_LIFT, enabled)
            .apply()
    }

    fun setAutoSdrDimmerEnabled(context: Context, enabled: Boolean) {
        _autoSdrDimmerEnabled.value = enabled
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_SDR_DIMMER, enabled)
            .apply()
    }

    fun setStartupWarmupBudgetEnabled(context: Context, enabled: Boolean) {
        _startupWarmupBudgetEnabled.value = enabled
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_STARTUP_WARMUP_BUDGET, enabled)
            .apply()
    }

    fun setProjectorColorCalmEnabled(context: Context, enabled: Boolean) {
        initialized = true
        _projectorColorCalmEnabled.value = enabled
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_PROJECTOR_COLOR_CALM, enabled)
            .apply()
    }

    fun blacklistStreamForSession(urlOrHash: String?) {
        val key = urlOrHash?.trim()?.takeIf { it.isNotBlank() } ?: return
        sessionBlacklistedUrls.add(key)
    }

    fun isBlacklistedForSession(urlOrHash: String?): Boolean {
        val key = urlOrHash?.trim()?.takeIf { it.isNotBlank() } ?: return false
        return sessionBlacklistedUrls.contains(key)
    }

    fun toggleStatsHudActive() {
        _statsHudActive.value = !_statsHudActive.value
    }

    fun setStatsHudActive(active: Boolean) {
        _statsHudActive.value = active
    }

    fun setCustomBackdrop(context: Context, contentId: String, url: String) {
        if (contentId.isBlank() || url.isBlank()) return
        ensureLoaded(context)
        val updated = _customBackdrops.value.toMutableMap()
        updated[contentId] = url
        _customBackdrops.value = updated
        persistCustomBackdrops(context, updated)
    }

    fun mergeCustomBackdrops(context: Context, remote: Map<String, String>) {
        if (remote.isEmpty()) return
        ensureLoaded(context)
        val merged = _customBackdrops.value.toMutableMap()
        var changed = false
        remote.forEach { (id, url) ->
            val cleanId = id.trim()
            val cleanUrl = url.trim()
            if (cleanId.isNotEmpty() && cleanUrl.isNotEmpty() && merged[cleanId] != cleanUrl) {
                merged[cleanId] = cleanUrl
                changed = true
            }
        }
        if (changed) {
            _customBackdrops.value = merged
            persistCustomBackdrops(context, merged)
        }
    }

    fun clearCustomBackdrop(context: Context, contentId: String) {
        if (contentId.isBlank()) return
        ensureLoaded(context)
        val updated = _customBackdrops.value.toMutableMap()
        if (updated.remove(contentId) != null) {
            _customBackdrops.value = updated
            persistCustomBackdrops(context, updated)
        }
    }

    private fun persistCustomBackdrops(context: Context, map: Map<String, String>) {
        val obj = org.json.JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CUSTOM_BACKDROPS, obj.toString())
            .apply()
    }

    fun clearSessionBlacklist() {
        sessionBlacklistedUrls.clear()
    }
}
