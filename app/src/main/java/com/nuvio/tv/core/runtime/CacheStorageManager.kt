package com.nuvio.tv.core.runtime

import android.content.Context
import coil3.SingletonImageLoader
import java.io.File
import java.util.Locale

data class CacheStorageBreakdown(
    val imageCacheMb: Double = 0.0,
    val subtitleCacheMb: Double = 0.0,
    val seekPreviewCacheMb: Double = 0.0,
    val otherLogsCacheMb: Double = 0.0
) {
    val totalMb: Double
        get() = imageCacheMb + subtitleCacheMb + seekPreviewCacheMb + otherLogsCacheMb

    fun formatTotal(): String = String.format(Locale.US, "%.1f MB", totalMb)
    fun formatSummary(): String = String.format(
        Locale.US,
        "Images %.1f MB · Subs %.1f MB · Previews %.1f MB · Other %.1f MB",
        imageCacheMb,
        subtitleCacheMb,
        seekPreviewCacheMb,
        otherLogsCacheMb
    )
}

/**
 * Reports disk cache usage across Coil images, subtitles, seek thumbnails, and logs,
 * and supports one-click cleanup plus optional weekly auto-trim on 2 GB Jio STBs.
 */
object CacheStorageManager {
    private const val PREFS_NAME = "nuvio_cinema_cache_mgr"
    private const val KEY_AUTO_TRIM = "weekly_auto_trim_enabled"
    private const val KEY_LAST_TRIM_MS = "last_trim_epoch_ms"
    private const val WEEK_MS = 7L * 24L * 60L * 60L * 1000L

    fun isWeeklyAutoTrimEnabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTO_TRIM, true)

    fun setWeeklyAutoTrimEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_TRIM, enabled)
            .apply()
    }

    fun inspect(context: Context): CacheStorageBreakdown {
        val cacheDir = context.applicationContext.cacheDir
        val filesDir = context.applicationContext.filesDir
        var imgBytes = 0L
        var subBytes = 0L
        var seekBytes = 0L
        var otherBytes = 0L

        cacheDir.listFiles()?.forEach { child ->
            val size = dirSizeBytes(child)
            val name = child.name.lowercase(Locale.US)
            when {
                "image" in name || "coil" in name -> imgBytes += size
                "sub" in name -> subBytes += size
                "seek" in name || "thumb" in name || "preview" in name -> seekBytes += size
                else -> otherBytes += size
            }
        }
        filesDir.listFiles()?.forEach { child ->
            val name = child.name.lowercase(Locale.US)
            if ("log" in name || "crash" in name) {
                otherBytes += dirSizeBytes(child)
            }
        }
        val mb = 1024.0 * 1024.0
        return CacheStorageBreakdown(
            imageCacheMb = imgBytes / mb,
            subtitleCacheMb = subBytes / mb,
            seekPreviewCacheMb = seekBytes / mb,
            otherLogsCacheMb = otherBytes / mb
        )
    }

    fun cleanStaleCache(context: Context): CacheStorageBreakdown {
        val ctx = context.applicationContext
        runCatching {
            SingletonImageLoader.get(ctx).memoryCache?.clear()
        }
        val cacheDir = ctx.cacheDir
        cacheDir.listFiles()?.forEach { child ->
            val name = child.name.lowercase(Locale.US)
            if ("image" in name || "coil" in name || "sub" in name || "seek" in name || "thumb" in name || "preview" in name || "log" in name || "tmp" in name) {
                runCatching { child.deleteRecursively() }
            }
        }
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_TRIM_MS, System.currentTimeMillis())
            .apply()
        return inspect(ctx)
    }

    fun maybeRunWeeklyAutoTrim(context: Context) {
        val ctx = context.applicationContext
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_AUTO_TRIM, true)) return
        val last = prefs.getLong(KEY_LAST_TRIM_MS, 0L)
        if (System.currentTimeMillis() - last < WEEK_MS) return
        val breakdown = inspect(ctx)
        if (breakdown.totalMb >= 120.0) {
            cleanStaleCache(ctx)
        } else {
            prefs.edit().putLong(KEY_LAST_TRIM_MS, System.currentTimeMillis()).apply()
        }
    }

    private fun dirSizeBytes(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        var total = 0L
        file.walkTopDown().forEach { f ->
            if (f.isFile) total += f.length()
        }
        return total
    }
}
