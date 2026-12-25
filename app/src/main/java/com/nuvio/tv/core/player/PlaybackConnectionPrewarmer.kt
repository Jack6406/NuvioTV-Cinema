package com.nuvio.tv.core.player

import android.os.SystemClock
import android.util.Log
import com.nuvio.tv.ui.screens.player.PlayerPlaybackNetworking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "PlaybackPrewarm"
private const val RECENTLY_WARMED_MS = 60_000L
private const val REDIRECT_CACHE_TTL_MS = 180_000L
private const val FOCUS_DWELL_MS = 320L
private const val PREWARM_CALL_TIMEOUT_S = 6L

/**
 * Opens DNS + TLS connections to stream servers before ExoPlayer asks for them AND caches
 * post-302 redirect CDN URLs so playback skips redirect round-trips on Frame 1.
 *
 * Uses [PlayerPlaybackNetworking.playbackHttpClient] so the warmed socket sits directly in
 * ExoPlayer's shared OkHttp connection pool.
 */
@Singleton
class PlaybackConnectionPrewarmer @Inject constructor() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val recentlyWarmed = ConcurrentHashMap<String, Long>()
    private var pendingFocusPrewarm: Job? = null

    private data class ResolvedRedirectEntry(
        val finalUrl: String,
        val resolvedAtMs: Long
    )

    companion object {
        private val resolvedRedirects = ConcurrentHashMap<String, ResolvedRedirectEntry>()

        /**
         * Returns the pre-resolved final CDN URL (post-302 redirect) if [originalUrl] was warmed
         * recently, otherwise returns [originalUrl] unchanged.
         */
        fun lookupPrewarmedUrl(originalUrl: String): String {
            val entry = resolvedRedirects[originalUrl] ?: return originalUrl
            val age = SystemClock.elapsedRealtime() - entry.resolvedAtMs
            if (age > REDIRECT_CACHE_TTL_MS) {
                resolvedRedirects.remove(originalUrl)
                return originalUrl
            }
            return entry.finalUrl
        }
    }

    /** Warm [url] immediately (speculatively prefetched or selected for Auto-Play). */
    fun prewarm(url: String?, headers: Map<String, String>? = null) {
        if (!JioStbPreferences.fastPlaybackStartEnabled.value) return
        val target = url?.takeIf { it.isHttpUrl() } ?: return
        val now = SystemClock.elapsedRealtime()
        val last = recentlyWarmed[target]
        if (last != null && now - last < RECENTLY_WARMED_MS) return
        if (recentlyWarmed.size > 64) recentlyWarmed.clear()
        recentlyWarmed[target] = now
        scope.launch { warm(target, headers.orEmpty()) }
    }

    /** Warm [url] once D-pad focus rests on its row in the stream picker. */
    fun prewarmAfterDwell(url: String?, headers: Map<String, String>? = null) {
        pendingFocusPrewarm?.cancel()
        if (!JioStbPreferences.fastPlaybackStartEnabled.value || url?.isHttpUrl() != true) return
        pendingFocusPrewarm = scope.launch {
            delay(FOCUS_DWELL_MS)
            prewarm(url, headers)
        }
    }

    private fun warm(url: String, headers: Map<String, String>) {
        runCatching {
            val client = PlayerPlaybackNetworking.playbackHttpClient
                .newBuilder()
                .callTimeout(PREWARM_CALL_TIMEOUT_S, TimeUnit.SECONDS)
                .build()
            val reqBuilder = Request.Builder()
                .url(url)
                .header("Range", "bytes=0-1")
            val mergedHeaders = PlayerPlaybackNetworking.resolvePlaybackHeadersForUrl(url, headers)
            mergedHeaders.forEach { (k, v) ->
                if (!k.equals("Range", ignoreCase = true) && k.isNotBlank()) {
                    reqBuilder.header(k, v)
                }
            }
            client.newCall(reqBuilder.build()).execute().use { response ->
                val finalUrl = response.request.url.toString()
                if (response.isSuccessful && finalUrl.isHttpUrl() && finalUrl != url) {
                    if (resolvedRedirects.size > 64) resolvedRedirects.clear()
                    resolvedRedirects[url] = ResolvedRedirectEntry(
                        finalUrl = finalUrl,
                        resolvedAtMs = SystemClock.elapsedRealtime()
                    )
                    Log.d(TAG, "Cached 302 redirect for ${url.toHttpUrlOrNull()?.host} -> ${finalUrl.toHttpUrlOrNull()?.host}")
                }
            }
        }.onFailure { err ->
            Log.v(TAG, "Prewarm skipped for ${url.toHttpUrlOrNull()?.host}: ${err.message}")
        }
    }

    private fun String.isHttpUrl(): Boolean =
        startsWith("http://", ignoreCase = true) || startsWith("https://", ignoreCase = true)
}
