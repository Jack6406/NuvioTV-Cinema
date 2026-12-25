package com.nuvio.tv.core.streams

import android.util.Log
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.player.JioStbPreferences
import com.nuvio.tv.core.player.PlaybackConnectionPrewarmer
import com.nuvio.tv.domain.model.enabledAddons
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.StreamRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "StreamPrefetcher"
private const val FOCUS_DWELL_MS = 450L
private const val PREWARM_WAIT_TIMEOUT_MS = 6_000L

/**
 * Starts cached stream searches before the user clicks Play AND speculatively pre-warms
 * the #1 ranked cached stream's TCP/TLS socket + 302 CDN redirect URL.
 */
@Singleton
class StreamPrefetcher @Inject constructor(
    private val streamRepository: StreamRepository,
    private val addonRepository: AddonRepository,
    private val playbackConnectionPrewarmer: PlaybackConnectionPrewarmer,
    private val okHttpClient: OkHttpClient
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pendingFocusPrefetch: Job? = null
    private var activeSearchJob: Job? = null
    private var lastPrefetchKey: String? = null

    /** Warm TorBox + installed addon hosts on app launch to eliminate cold DNS/TLS handshakes. */
    fun warmStartupHosts() {
        if (!JioStbPreferences.fastPlaybackStartEnabled.value) return
        scope.launch {
            val hosts = linkedSetOf("https://api.torbox.app")
            runCatching {
                addonRepository.getInstalledAddons()
                    .firstOrNull()
                    ?.enabledAddons()
                    ?.forEach { addon ->
                        addon.baseUrl.toHttpUrlOrNull()?.let { url ->
                            hosts.add("${url.scheme}://${url.host}")
                        }
                    }
            }
            val warmClient = okHttpClient.newBuilder()
                .callTimeout(4, TimeUnit.SECONDS)
                .build()
            coroutineScope {
                hosts.take(8).map { origin ->
                    async {
                        runCatching {
                            val req = Request.Builder().url(origin).head().build()
                            warmClient.newCall(req).execute().close()
                        }
                    }
                }.awaitAll()
            }
            Log.d(TAG, "Warmed ${hosts.size.coerceAtMost(8)} startup hosts")
        }
    }

    /** A Details screen was opened: start speculative stream fetch + top-stream 302 prewarm. */
    fun prefetchOnOpen(type: String, videoId: String, season: Int? = null, episode: Int? = null) {
        if (!JioStbPreferences.prefetchOnOpenEnabled.value) return
        if (videoId.isBlank() || type.isBlank()) return
        val key = "$type|$videoId|${season ?: -1}|${episode ?: -1}"
        if (key == lastPrefetchKey && activeSearchJob?.isActive == true) return
        lastPrefetchKey = key
        startSpeculativeSearch(type, videoId, season, episode)
    }

    /** Dwell-gated prefetch for focused Continue Watching / episode cards. */
    fun prefetchAfterDwell(
        type: String,
        videoId: String,
        season: Int? = null,
        episode: Int? = null,
        dwellMs: Long = FOCUS_DWELL_MS
    ) {
        pendingFocusPrefetch?.cancel()
        if (!JioStbPreferences.prefetchOnOpenEnabled.value) return
        pendingFocusPrefetch = scope.launch {
            delay(dwellMs)
            prefetchOnOpen(type, videoId, season, episode)
        }
    }

    private fun startSpeculativeSearch(type: String, videoId: String, season: Int?, episode: Int?) {
        activeSearchJob?.cancel()
        activeSearchJob = scope.launch {
            withTimeoutOrNull(PREWARM_WAIT_TIMEOUT_MS) {
                var prewarmedUrl: String? = null
                streamRepository.getStreamsFromAllAddons(
                    type = type,
                    videoId = videoId,
                    season = season,
                    episode = episode,
                    forceRefresh = false
                )
                    .catch { err -> Log.v(TAG, "Prefetch ignored error: ${err.message}") }
                    .collect { result ->
                        if (result is NetworkResult.Success && prewarmedUrl == null) {
                            val flat = result.data.flatMap { it.streams }
                            val best = TrashGuidesRanker.findEarlyFireMatch(flat)
                                ?: TrashGuidesRanker.selectBest(
                                    flat.filter { !it.isExternal() && it.getStreamUrl() != null && TrashGuidesRanker.isCachedOrDirect(it) }
                                )
                            val bestUrl = best?.getStreamUrl()
                            if (bestUrl != null) {
                                prewarmedUrl = bestUrl
                                playbackConnectionPrewarmer.prewarm(
                                    url = bestUrl,
                                    headers = best.behaviorHints?.proxyHeaders?.request
                                )
                            }
                        }
                    }
            }
        }
    }
}
