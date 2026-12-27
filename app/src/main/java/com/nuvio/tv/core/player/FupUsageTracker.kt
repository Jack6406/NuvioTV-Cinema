package com.nuvio.tv.core.player

import android.content.Context
import android.net.TrafficStats
import android.os.Process
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class FupUsageSnapshot(
    val monthKey: String = "",
    val usedBytes: Long = 0L,
    val capBytes: Long = FupUsageTracker.DEFAULT_MONTHLY_CAP_BYTES,
    val autoDataSaverEnabled: Boolean = true
) {
    val usedGb: Double get() = usedBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
    val usedTb: Double get() = usedGb / 1024.0
    val capTb: Double get() = capBytes.toDouble() / (1024.0 * 1024.0 * 1024.0 * 1024.0)
    val percentUsed: Int
        get() = if (capBytes <= 0L) 0 else ((usedBytes.toDouble() / capBytes.toDouble()) * 100.0).toInt().coerceIn(0, 999)

    fun formatSummary(): String {
        val usedStr = if (usedGb >= 1024.0) {
            String.format(Locale.US, "%.2f TB", usedTb)
        } else {
            String.format(Locale.US, "%.1f GB", usedGb)
        }
        return String.format(Locale.US, "%s / %.1f TB (%d%%)", usedStr, capTb, percentUsed)
    }
}

/**
 * Tracks monthly app network usage via kernel [TrafficStats.getUidRxBytes] with automatic
 * calendar-month rollover and reboot-safe delta accounting (default 3.3 TB Airtel FUP cap).
 */
object FupUsageTracker {
    private const val PREFS_NAME = "nuvio_fup_usage_tracker"
    private const val KEY_MONTH = "month_key"
    private const val KEY_USED_BYTES = "used_bytes"
    private const val KEY_LAST_UID_RX = "last_uid_rx"
    private const val KEY_AUTO_DATA_SAVER = "auto_data_saver"
    private const val AUTO_DATA_SAVER_THRESHOLD_PCT = 80

    // 3.3 TB (3300 GiB) Airtel Xstream Fiber monthly FUP cap.
    const val DEFAULT_MONTHLY_CAP_BYTES: Long = 3_300L * 1024L * 1024L * 1024L

    private val lock = Any()
    private val _usage = MutableStateFlow(FupUsageSnapshot())
    val usage: StateFlow<FupUsageSnapshot> = _usage.asStateFlow()

    fun init(context: Context) {
        sample(context)
    }

    fun sample(context: Context): FupUsageSnapshot {
        val appContext = context.applicationContext
        synchronized(lock) {
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val currentMonth = currentMonthKey()
            val savedMonth = prefs.getString(KEY_MONTH, null)
            var usedBytes = if (savedMonth == currentMonth) {
                prefs.getLong(KEY_USED_BYTES, 0L).coerceAtLeast(0L)
            } else {
                0L
            }
            val lastUidRx = prefs.getLong(KEY_LAST_UID_RX, -1L)
            val currentUidRx = runCatching { TrafficStats.getUidRxBytes(Process.myUid()) }.getOrDefault(-1L)

            if (currentUidRx >= 0L) {
                if (lastUidRx >= 0L) {
                    val delta = if (currentUidRx >= lastUidRx) {
                        currentUidRx - lastUidRx
                    } else {
                        // Device rebooted: TrafficStats counter reset to 0.
                        currentUidRx
                    }
                    if (delta > 0L) {
                        usedBytes += delta
                    }
                }
                prefs.edit()
                    .putString(KEY_MONTH, currentMonth)
                    .putLong(KEY_USED_BYTES, usedBytes)
                    .putLong(KEY_LAST_UID_RX, currentUidRx)
                    .apply()
            } else if (savedMonth != currentMonth) {
                prefs.edit()
                    .putString(KEY_MONTH, currentMonth)
                    .putLong(KEY_USED_BYTES, usedBytes)
                    .apply()
            }

            val autoDataSaver = prefs.getBoolean(KEY_AUTO_DATA_SAVER, true)
            val snap = FupUsageSnapshot(
                monthKey = currentMonth,
                usedBytes = usedBytes,
                capBytes = DEFAULT_MONTHLY_CAP_BYTES,
                autoDataSaverEnabled = autoDataSaver
            )
            _usage.value = snap

            // Optional safety net: switch to Data Saver 4K when >= 80% of 3.3 TB is used.
            if (autoDataSaver &&
                snap.percentUsed >= AUTO_DATA_SAVER_THRESHOLD_PCT &&
                JioStbPreferences.streamProfile.value == StreamSelectionProfile.BEST_4K_HDR10
            ) {
                JioStbPreferences.setStreamProfile(appContext, StreamSelectionProfile.DATA_SAVER_4K)
            }
            return snap
        }
    }

    fun setAutoDataSaverEnabled(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        synchronized(lock) {
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_AUTO_DATA_SAVER, enabled)
                .apply()
            _usage.value = _usage.value.copy(autoDataSaverEnabled = enabled)
        }
    }

    fun resetMonth(context: Context) {
        val appContext = context.applicationContext
        synchronized(lock) {
            val currentMonth = currentMonthKey()
            val currentUidRx = runCatching { TrafficStats.getUidRxBytes(Process.myUid()) }.getOrDefault(-1L)
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val autoDataSaver = prefs.getBoolean(KEY_AUTO_DATA_SAVER, true)
            prefs.edit()
                .putString(KEY_MONTH, currentMonth)
                .putLong(KEY_USED_BYTES, 0L)
                .putLong(KEY_LAST_UID_RX, currentUidRx)
                .apply()
            _usage.value = FupUsageSnapshot(
                monthKey = currentMonth,
                usedBytes = 0L,
                capBytes = DEFAULT_MONTHLY_CAP_BYTES,
                autoDataSaverEnabled = autoDataSaver
            )
        }
    }

    private fun currentMonthKey(): String =
        SimpleDateFormat("yyyy-MM", Locale.US).format(Date())
}
