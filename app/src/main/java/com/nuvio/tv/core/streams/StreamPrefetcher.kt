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
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBadge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
private const val PREWARM_WAIT_TIMEOUT_MS = 12_000L

/**
 * Starts cached stream searches before the user clicks Play AND speculatively pre-warms
 * the #1 ranked cached stream's TCP/TLS socket + 302 CDN redirect URL.
 */
@Singleton
class StreamPrefetcher @Inject constructor(
    private val streamRepository: StreamRepository,
    private val addonRepository: AddonRepository,
    private val playbackConnectionPrewarmer: PlaybackConnectionPrewarmer,
    private val okHttpClient: OkHttpClient,
    private val streamBadgePresentation: StreamBadgePresentation
) {
    companion object {
        private val RX_4K = Regex("""\b(2160p|4k|uhd)\b""")
        private val RX_1080 = Regex("""\b1080p\b""")
        private val RX_720 = Regex("""\b720p\b""")
        private val RX_DV = Regex("""\b(dolby\s*vision|dovi|dv)\b""")
        private val RX_HDR10_PLUS = Regex("""hdr10\+""")
        private val RX_HDR10 = Regex("""\bhdr10\b""")
        private val RX_HDR = Regex("""\bhdr\b""")
        private val RX_ATMOS = Regex("""\batmos\b""")
        private val RX_TRUEHD = Regex("""\btruehd\b""")
        private val RX_DTSHD = Regex("""\bdts[-.\s]?hd\b""")
        private val RX_DDP = Regex("""\b(ddp|dd\+|eac3)\b""")
        private val RX_71 = Regex("""\b7\.1\b""")
        private val RX_51 = Regex("""\b5\.1\b""")
        private val RX_REMUX = Regex("""\bremux\b""")
        private val RX_BLURAY = Regex("""\b(blu[-.\s]?ray|bdrip|brrip)\b""")
        private val RX_WEBDL = Regex("""\bweb[-.\s]?dl\b""")
        private val RX_WEBRIP = Regex("""\bwebrip\b""")
        private val RX_HEVC = Regex("""\b(hevc|h\.?265|x265)\b""")
        private val RX_AV1 = Regex("""\bav1\b""")
        private val RX_SIZE = Regex("""(\d+(?:\.\d+)?)\s*(gb|mb)""", RegexOption.IGNORE_CASE)
        private val RX_TORBOX = Regex("""(?i)(\[tb\b|torbox|\btb\s*[⚡⏳⬇☁+])""")
        private val RX_UNCACHED = Regex("""(?i)(⏳|⬇|☁|\buncached\b|\bdownload\b|\btb-\]|\[tb\s*⏳|\[tb\s*⬇)""")
        private val RX_CACHED = Regex("""(?i)(⚡|\bcached\b|\binstant\b|\[tb\+\]|\[tb\s*⚡)""")

        private val _winningBadgesByVideoId = MutableStateFlow<Map<String, List<String>>>(emptyMap())
        val winningBadgesByVideoId: StateFlow<Map<String, List<String>>> = _winningBadgesByVideoId.asStateFlow()

        private val _winningStreamBadgesByVideoId = MutableStateFlow<Map<String, List<StreamBadge>>>(emptyMap())
        val winningStreamBadgesByVideoId: StateFlow<Map<String, List<StreamBadge>>> = _winningStreamBadgesByVideoId.asStateFlow()

        private val _winningUncachedTorBoxByVideoId = MutableStateFlow<Map<String, Boolean>>(emptyMap())
        val winningUncachedTorBoxByVideoId: StateFlow<Map<String, Boolean>> = _winningUncachedTorBoxByVideoId.asStateFlow()

        fun isUncachedTorBoxText(raw: String?): Boolean {
            if (raw.isNullOrBlank()) return false
            if (!RX_TORBOX.containsMatchIn(raw)) return false
            if (RX_CACHED.containsMatchIn(raw)) return false
            return RX_UNCACHED.containsMatchIn(raw) || raw.contains("[TB]", ignoreCase = true)
        }

        fun isUncachedTorBoxStream(stream: Stream): Boolean {
            if (stream.debridCacheStatus?.state == com.nuvio.tv.domain.model.StreamDebridCacheState.CACHED) return false
            val combined = "${stream.name.orEmpty()} ${stream.title.orEmpty()} ${stream.description.orEmpty()}"
            if (stream.debridCacheStatus?.state == com.nuvio.tv.domain.model.StreamDebridCacheState.NOT_CACHED) {
                return RX_TORBOX.containsMatchIn(combined) || stream.addonName.contains("torbox", ignoreCase = true)
            }
            return isUncachedTorBoxText(combined)
        }

        internal fun publishWinningBadges(
            videoId: String,
            stream: Stream,
            customBadges: List<StreamBadge> = emptyList()
        ) {
            val baseId = videoId.substringBefore(":")
            val uncachedTb = isUncachedTorBoxStream(stream)
            _winningUncachedTorBoxByVideoId.update { prev ->
                val updated = prev.toMutableMap()
                updated[videoId] = uncachedTb
                if (baseId.isNotBlank() && baseId != videoId) updated[baseId] = uncachedTb
                if (updated.size > 40) updated.keys.firstOrNull()?.let(updated::remove)
                updated
            }

            if (customBadges.isNotEmpty()) {
                _winningStreamBadgesByVideoId.update { prev ->
                    val updated = prev.toMutableMap()
                    updated[videoId] = customBadges
                    if (baseId.isNotBlank() && baseId != videoId) updated[baseId] = customBadges
                    if (updated.size > 40) updated.keys.firstOrNull()?.let(updated::remove)
                    updated
                }
            }

            val badges = extractWinningStreamBadges(stream)
            if (badges.isEmpty()) return
            _winningBadgesByVideoId.update { prev ->
                val updated = prev.toMutableMap()
                updated[videoId] = badges
                if (baseId.isNotBlank() && baseId != videoId) updated[baseId] = badges
                if (updated.size > 40) updated.keys.firstOrNull()?.let(updated::remove)
                updated
            }
        }

        private fun extractWinningStreamBadges(stream: Stream): List<String> {
            val raw = buildString {
                append(stream.name.orEmpty()).append(' ')
                append(stream.title.orEmpty()).append(' ')
                append(stream.description.orEmpty()).append(' ')
                append(stream.quality.orEmpty()).append(' ')
                append(stream.behaviorHints?.filename.orEmpty())
            }
            val lower = raw.lowercase()
            val out = LinkedHashSet<String>()

            when {
                RX_4K.containsMatchIn(lower) -> out += "4K"
                RX_1080.containsMatchIn(lower) -> out += "1080p"
                RX_720.containsMatchIn(lower) -> out += "720p"
                !stream.quality.isNullOrBlank() -> out += stream.quality.trim()
            }

            val hasDv = RX_DV.containsMatchIn(lower)
            val hasHdr10Plus = RX_HDR10_PLUS.containsMatchIn(lower)
            val hasHdr10 = RX_HDR10.containsMatchIn(lower)
            val hasHdr = RX_HDR.containsMatchIn(lower)
            when {
                hasDv && (hasHdr10Plus || hasHdr10 || hasHdr) -> out += "DV · HDR10"
                hasDv -> out += "DV"
                hasHdr10Plus -> out += "HDR10+"
                hasHdr10 -> out += "HDR10"
                hasHdr -> out += "HDR"
            }

            when {
                RX_ATMOS.containsMatchIn(lower) -> out += "Atmos"
                RX_TRUEHD.containsMatchIn(lower) -> out += "TrueHD"
                RX_DTSHD.containsMatchIn(lower) -> out += "DTS-HD"
                RX_DDP.containsMatchIn(lower) -> out += "DD+"
                RX_71.containsMatchIn(lower) -> out += "7.1"
                RX_51.containsMatchIn(lower) -> out += "5.1"
            }

            when {
                RX_REMUX.containsMatchIn(lower) -> out += "Remux"
                RX_BLURAY.containsMatchIn(lower) -> out += "BluRay"
                RX_WEBDL.containsMatchIn(lower) -> out += "WEB-DL"
                RX_WEBRIP.containsMatchIn(lower) -> out += "WEBRip"
            }

            when {
                RX_HEVC.containsMatchIn(lower) -> out += "HEVC"
                RX_AV1.containsMatchIn(lower) -> out += "AV1"
            }

            if (lower.contains("torbox") || raw.contains("TB+") || raw.contains("[TB]")) {
                out += "TorBox"
            } else if (TrashGuidesRanker.isCachedOrDirect(stream)) {
                out += "Cached"
            }

            val sizeMatch = RX_SIZE.find(raw)
            if (sizeMatch != null) {
                out += "${sizeMatch.groupValues[1]} ${sizeMatch.groupValues[2].uppercase()}"
            } else {
                val bytes = stream.behaviorHints?.videoSize ?: 0L
                if (bytes > 0L) {
                    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
                    out += if (gb >= 1.0) String.format(java.util.Locale.US, "%.1f GB", gb)
                    else "${(bytes / (1024L * 1024L)).coerceAtLeast(1L)} MB"
                }
            }

            return out.take(6).toList()
        }
    }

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
                            val playable = flat.filter { !it.isExternal() && !it.getStreamUrl().isNullOrBlank() }
                            val best = TrashGuidesRanker.findEarlyFireMatch(playable)
                                ?: TrashGuidesRanker.selectBest(
                                    playable.filter { TrashGuidesRanker.isCachedOrDirect(it) }
                                )
                                ?: TrashGuidesRanker.selectBest(playable)
                                ?: playable.firstOrNull()
                            val bestUrl = best?.getStreamUrl()
                            if (best != null && bestUrl != null) {
                                val customBadges = runCatching { streamBadgePresentation.matchStream(best) }
                                    .getOrElse { best.badges }
                                publishWinningBadges(videoId, best, customBadges)
                                prewarmedUrl = bestUrl
                                MeteorCacheHistory.recordAll(
                                    streams = streams,
                                    isUncached = { isUncachedTorBoxStream(it) },
                                    isKnownCached = { !isUncachedTorBoxStream(it) && TrashGuidesRanker.isCachedOrDirect(it) }
                                )
                                // Only prewarm cached/direct streams so we don't trigger uncached TorBox handlers early.
                                if (!isUncachedTorBoxStream(best) && TrashGuidesRanker.isCachedOrDirect(best)) {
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
}
