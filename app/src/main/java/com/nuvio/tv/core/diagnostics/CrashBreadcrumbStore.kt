package com.nuvio.tv.core.diagnostics

import android.app.ActivityManager
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CrashBreadcrumb(
    val timestampLabel: String,
    val screen: String,
    val availRamMb: Long,
    val summary: String
)

/**
 * Lightweight local ring buffer storing the last 3 uncaught crashes / OOM summaries
 * so issues can be inspected directly inside Settings -> About without adb logcat.
 */
object CrashBreadcrumbStore {
    private const val PREFS_NAME = "nuvio_cinema_crash_breadcrumbs"
    private const val KEY_LIST = "breadcrumbs_json"
    private const val MAX_ITEMS = 3

    @Volatile
    private var installed = false

    @Volatile
    private var lastScreen: String = "Launch"

    fun updateScreen(name: String?) {
        if (!name.isNullOrBlank()) {
            lastScreen = name.substringBefore('?').substringBefore('/')
        }
    }

    fun install(context: Context) {
        if (installed) return
        installed = true
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { record(appContext, throwable) }
            previous?.uncaughtException(thread, throwable)
        }
    }

    private fun record(context: Context, throwable: Throwable) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        val availMb = memInfo.availMem / (1024L * 1024L)
        val ts = SimpleDateFormat("dd MMM HH:mm", Locale.US).format(Date())
        val summary = "${throwable.javaClass.simpleName}: ${throwable.message?.take(140) ?: "No message"}"

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val arr = runCatching { JSONArray(prefs.getString(KEY_LIST, "[]")) }.getOrDefault(JSONArray())
        val next = JSONArray()
        next.put(
            JSONObject()
                .put("ts", ts)
                .put("screen", lastScreen)
                .put("ramMb", availMb)
                .put("summary", summary)
        )
        for (i in 0 until arr.length()) {
            if (next.length() >= MAX_ITEMS) break
            next.put(arr.get(i))
        }
        prefs.edit().putString(KEY_LIST, next.toString()).commit()
    }

    fun getRecent(context: Context): List<CrashBreadcrumb> {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LIST, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        CrashBreadcrumb(
                            timestampLabel = o.optString("ts", "Unknown"),
                            screen = o.optString("screen", "Unknown"),
                            availRamMb = o.optLong("ramMb", 0L),
                            summary = o.optString("summary", "Crash")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun clear(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_LIST)
            .apply()
    }
}
