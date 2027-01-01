package com.nuvio.tv.core.streams

import com.nuvio.tv.core.player.JioStbPreferences
import com.nuvio.tv.core.player.StreamSelectionProfile
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamDebridCacheState

/**
 * TRaSH Guides-inspired stream scorer tailored for Jio STB (S905X4) + XGIMI Elfin Flip HDR10
 * + Airtel FUP Guard.
 *
 * Scoring honors:
 * 1. Session dead-link blacklist (hard reject)
 * 2. Active [StreamSelectionProfile] (4K HDR10 Best / Data Saver 4K <= 25 GB / 1080p Best)
 * 3. Airtel FUP Guard file-size ceiling
 * 4. Instant / Debrid-cached availability
 * 5. Resolution, source tier (Blu-ray / WEB-DL / Remux), HDR10 preference, and TRaSH release groups
 */
object TrashGuidesRanker {

    private val CAM_REGEX = Regex(
        """(?i)\b(cam|camrip|hdcam|ts|hdts|telesync|telecine|tc|scr|dvdscr|r5|workprint|sample)\b"""
    )
    private val HARDCODED_REGEX = Regex(
        """(?i)\b(hc|korsub|hardsub|3d|hsbs|hou)\b"""
    )
    private val REMUX_REGEX = Regex("""(?i)\bremux\b""")
    private val BLURAY_REGEX = Regex("""(?i)\b(blu[-.\s]?ray|bdrip|brrip|uhd[-.\s]?rip)\b""")
    private val WEBDL_REGEX = Regex("""(?i)\b(web[-.\s]?dl|webdl)\b""")
    private val WEBRIP_REGEX = Regex("""(?i)\bweb[-.\s]?rip\b""")
    private val HDTV_REGEX = Regex("""(?i)\b(hdtv|pdtv)\b""")
    private val DVDRIP_REGEX = Regex("""(?i)\b(dvdrip|dvd)\b""")

    private val RES_4K_REGEX = Regex("""(?i)\b(2160p|4k|uhd)\b""")
    private val RES_1080_REGEX = Regex("""(?i)\b(1080p|1080i|fhd)\b""")
    private val RES_720_REGEX = Regex("""(?i)\b(720p|hd)\b""")
    private val RES_SD_REGEX = Regex("""(?i)\b(480p|360p|576p|sd)\b""")

    private val TIER1_BLURAY_GROUPS = Regex(
        """(?i)(?:^|[\s.\-_\[(\/])(framestor|epsilon|cinephiles|kralimarko|triton|bmf|ctrlhd|don|ebp|hidt|hifi|ncmt|ntb|sbr|tayto|zq|hone|playbd|w4nk3r|c0ke|decibel|d-z0n3|ift|pter|viethd|wiki)(?:$|[\s.\-_\]\)\/])"""
    )
    private val TIER1_WEB_GROUPS = Regex(
        """(?i)(?:^|[\s.\-_\[(\/])(flux|ntb|ntg|cmrg|kitsune|tepes|smurf|peculate|ethel|nosivid|playweb|rawr|rtn|successfulcrab|t6d|tommy|xebec|monkee|byndr|kings|mzabi|cakes|glhf|ggez|syg|edith|kogi|syncopy|deflate)(?:$|[\s.\-_\]\)\/])"""
    )
    private val LOW_QUALITY_GROUPS = Regex(
        """(?i)(?:^|[\s.\-_\[(\/])(yify|yts|psa|megusta|eztv|fgt|stuttershit|bone|pahe|galaxyrg|galaxytv|tgx|x0r|rmteam|worldmkv|ion10|rarbg)(?:$|[\s.\-_\]\)\/])"""
    )

    private val DV_REGEX = Regex("""(?i)(?:^|[^a-z0-9])(?:dv|dovi|dolby[ ._-]?vision)(?:$|[^a-z0-9])""")
    private val HDR10PLUS_REGEX = Regex("""(?i)(?:^|[^a-z0-9])(?:hdr10\+|hdr10plus)(?:$|[^a-z0-9])""")
    private val HDR10_REGEX = Regex("""(?i)(?:^|[^a-z0-9])(?:hdr10\+|hdr10plus|hdr10)(?:$|[^a-z0-9])""")
    private val HDR_REGEX = Regex("""(?i)(?:^|[^a-z0-9])(?:hdr10\+|hdr10plus|hdr10|hdr|hlg)(?:$|[^a-z0-9])""")
    private val TEN_BIT_REGEX = Regex("""(?i)\b10[\s.\-]?bit\b""")

    private val LOSSLESS_AUDIO_REGEX = Regex("""(?i)\b(truehd|atmos|dts[\s.\-]?hd[\s.\-]?ma|dts[\s.\-]?x|lpcm|flac)\b""")
    private val DDP_REGEX = Regex("""(?i)\b(ddp|dd\+|eac3|e-ac-3|dd5\.1|ac3)\b""")
    private val DTS_REGEX = Regex("""(?i)\bdts\b""")

    private val HEVC_REGEX = Regex("""(?i)\b(hevc|x265|h\.?265)\b""")
    private val AV1_REGEX = Regex("""(?i)\bav1\b""")
    private val AVC_REGEX = Regex("""(?i)\b(avc|x264|h\.?264)\b""")

    private val PROPER_REGEX = Regex("""(?i)\b(proper|repack|rerip)\b""")
    private val IMAX_ENHANCED_REGEX = Regex("""(?i)\bimax[-.\s]?enhanced\b""")
    private val IMAX_REGEX = Regex("""(?i)\bimax\b""")
    private val OPEN_MATTE_REGEX = Regex("""(?i)\bopen[-.\s]?matte\b""")
    private val CACHED_TEXT_REGEX = Regex("""(?i)(⚡|\bcached\b|\binstant\b|\[(tb|rd|ad|pm|dl|ed|oc)\+\])""")
    private val SIZE_GB_REGEX = Regex("""(?i)(\d+(?:\.\d+)?)\s*(gb|gib)\b""")
    private val SIZE_MB_REGEX = Regex("""(?i)(\d+(?:\.\d+)?)\s*(mb|mib)\b""")

    fun estimateSizeGb(stream: Stream): Double? {
        val hintBytes = stream.behaviorHints?.videoSize
        if (hintBytes != null && hintBytes > 0L) {
            return hintBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
        }
        val text = buildText(stream)
        SIZE_GB_REGEX.find(text)?.let { match ->
            match.groupValues[1].toDoubleOrNull()?.let { return it }
        }
        SIZE_MB_REGEX.find(text)?.let { match ->
            match.groupValues[1].toDoubleOrNull()?.let { return it / 1024.0 }
        }
        return null
    }

    fun isCachedOrDirect(stream: Stream): Boolean {
        if (stream.debridCacheStatus?.state == StreamDebridCacheState.CACHED) return true
        if (stream.debridCacheStatus?.state == StreamDebridCacheState.NOT_CACHED) return false
        if (stream.getStreamUrl() != null && !stream.isTorrent()) return true
        return CACHED_TEXT_REGEX.containsMatchIn(buildText(stream))
    }

    fun exceedsFupCap(stream: Stream): Boolean {
        val maxGb = JioStbPreferences.effectiveMaxFileSizeGb()
        if (maxGb <= 0) return false
        val sizeGb = estimateSizeGb(stream) ?: return false
        return sizeGb > maxGb.toDouble()
    }

    fun score(stream: Stream): Int {
        if (JioStbPreferences.deadLinkAutoSkipEnabled.value) {
            val url = stream.getStreamUrl() ?: stream.url
            val hash = stream.getEffectiveInfoHash()
            if (JioStbPreferences.isBlacklistedForSession(url) ||
                JioStbPreferences.isBlacklistedForSession(hash)
            ) {
                return Int.MIN_VALUE
            }
        }

        val text = buildText(stream)
        var points = 0

        // 1. Instant / Debrid cache status
        val cacheState = stream.debridCacheStatus?.state
        val isCached = cacheState == StreamDebridCacheState.CACHED ||
            (cacheState == null && (stream.getStreamUrl() != null || CACHED_TEXT_REGEX.containsMatchIn(text)))
        if (isCached) {
            points += 400
        } else if (cacheState == StreamDebridCacheState.NOT_CACHED) {
            points -= 600
        }

        // 2. Reject CAM / TS / Hardcoded
        if (CAM_REGEX.containsMatchIn(text)) points -= 1000
        if (HARDCODED_REGEX.containsMatchIn(text)) points -= 400

        // 3. Resolution & Stream Brain Profile weighting
        val is4k = RES_4K_REGEX.containsMatchIn(text) || stream.qualityValue >= 2160
        val is1080 = !is4k && (RES_1080_REGEX.containsMatchIn(text) || stream.qualityValue in 1000..1200)
        val is720 = !is4k && !is1080 && (RES_720_REGEX.containsMatchIn(text) || stream.qualityValue in 700..799)
        val isSd = !is4k && !is1080 && !is720 && RES_SD_REGEX.containsMatchIn(text)

        val isRemux = REMUX_REGEX.containsMatchIn(text)
        val isBluray = BLURAY_REGEX.containsMatchIn(text)
        val isWebDl = WEBDL_REGEX.containsMatchIn(text)
        val isWebRip = WEBRIP_REGEX.containsMatchIn(text)

        val profile = JioStbPreferences.streamProfile.value
        when (profile) {
            StreamSelectionProfile.BEST_4K_HDR10 -> {
                points += when {
                    is4k -> 320
                    is1080 -> 200
                    is720 -> 90
                    isSd -> -150
                    else -> 80
                }
                // On 1080p HDR10 projector + S905X4, 4K Blu-ray encode / WEB-DL starts faster than huge Remuxes
                points += when {
                    is4k && isBluray && !isRemux -> 190
                    is4k && isWebDl -> 170
                    isRemux -> 145
                    isBluray -> 160
                    isWebDl -> 140
                    isWebRip -> 100
                    HDTV_REGEX.containsMatchIn(text) -> 50
                    DVDRIP_REGEX.containsMatchIn(text) -> -100
                    else -> 40
                }
            }

            StreamSelectionProfile.DATA_SAVER_4K -> {
                points += when {
                    is4k -> 310
                    is1080 -> 220
                    is720 -> 100
                    isSd -> -150
                    else -> 80
                }
                points += when {
                    is4k && isWebDl -> 185
                    is4k && isBluray && !isRemux -> 175
                    isBluray && !isRemux -> 160
                    isWebDl -> 150
                    isRemux -> 40 // deprioritize huge remuxes in Data Saver
                    isWebRip -> 110
                    else -> 40
                }
            }

            StreamSelectionProfile.BEST_1080P -> {
                points += when {
                    is1080 -> 340
                    is4k -> 140
                    is720 -> 160
                    isSd -> -120
                    else -> 90
                }
                points += when {
                    is1080 && isBluray && !isRemux -> 190
                    is1080 && isWebDl -> 175
                    is1080 && isRemux -> 155
                    isWebRip -> 115
                    else -> 50
                }
            }
        }

        // 4. FUP Guard penalty (soft penalty here; hard filter applied in selectBest)
        val maxGb = JioStbPreferences.effectiveMaxFileSizeGb()
        val sizeGb = estimateSizeGb(stream)
        if (maxGb > 0 && sizeGb != null && sizeGb > maxGb.toDouble()) {
            points -= 750
        }

        // 5. Format tier weighting (XGIMI Elfin Flip):
        // Exact priority: 4K SDR > 1080p SDR > 4K HDR > 4K HDR10 > 4K DV
        val hasDv = DV_REGEX.containsMatchIn(text)
        val hasHdr10 = HDR10_REGEX.containsMatchIn(text) || HDR10PLUS_REGEX.containsMatchIn(text)
        val hasAnyHdr = hasHdr10 || HDR_REGEX.containsMatchIn(text)
        val isSdr = !hasDv && !hasAnyHdr
        points += when {
            is4k && isSdr -> 500
            is1080 && isSdr -> 380
            is4k && !hasDv && hasAnyHdr && !hasHdr10 -> 240
            is4k && !hasDv && hasHdr10 -> 120
            is4k && hasDv && hasAnyHdr -> -220
            hasDv -> -380
            else -> 0
        }
        if (TEN_BIT_REGEX.containsMatchIn(text)) points += 15

        // 6. Audio & Codec quality
        when {
            LOSSLESS_AUDIO_REGEX.containsMatchIn(text) -> points += 45
            DDP_REGEX.containsMatchIn(text) -> points += 35
            DTS_REGEX.containsMatchIn(text) -> points += 25
        }
        when {
            HEVC_REGEX.containsMatchIn(text) -> points += 30
            AV1_REGEX.containsMatchIn(text) -> points += 20
            AVC_REGEX.containsMatchIn(text) -> points += 10
        }

        // 7. TRaSH release groups & Proper/Repack
        if (TIER1_BLURAY_GROUPS.containsMatchIn(text)) points += 80
        else if (TIER1_WEB_GROUPS.containsMatchIn(text)) points += 65
        else if (LOW_QUALITY_GROUPS.containsMatchIn(text)) points -= 120
        if (PROPER_REGEX.containsMatchIn(text)) points += 15

        // 8. IMAX Enhanced / IMAX / Open Matte preference (1080p IMAX/Open Matte still beats pure 4K HDR10)
        when {
            IMAX_ENHANCED_REGEX.containsMatchIn(text) -> points += 360
            IMAX_REGEX.containsMatchIn(text) -> points += 340
            OPEN_MATTE_REGEX.containsMatchIn(text) -> points += 330
        }

        return points
    }

    /**
     * Picks the highest-scoring stream from [candidates], enforcing FUP Guard when at least one
     * qualifying stream is under the cap.
     */
    fun isDolbyVision(stream: Stream): Boolean = DV_REGEX.containsMatchIn(buildText(stream))

    /**
     * Strict format priority tier (lower number = higher priority):
     * 0 = 4K SDR
     * 1 = 1080p SDR
     * 2 = 4K HDR (non-HDR10, non-DV)
     * 3 = 4K HDR10 / HDR10+ (non-DV)
     * 4 = 4K DV (DV+HDR10 or DV-only)
     * 5 = 1080p HDR / HDR10 / other playable formats
     * 6 = Cam / Hardcoded / Blacklisted
     */
    fun priorityTier(stream: Stream): Int {
        if (JioStbPreferences.deadLinkAutoSkipEnabled.value) {
            val url = stream.getStreamUrl() ?: stream.url
            val hash = stream.getEffectiveInfoHash()
            if (JioStbPreferences.isBlacklistedForSession(url) ||
                JioStbPreferences.isBlacklistedForSession(hash)
            ) {
                return 6
            }
        }
        val text = buildText(stream)
        if (CAM_REGEX.containsMatchIn(text) || HARDCODED_REGEX.containsMatchIn(text)) return 6

        val is4k = RES_4K_REGEX.containsMatchIn(text) || stream.qualityValue >= 2160
        val is1080 = !is4k && (RES_1080_REGEX.containsMatchIn(text) || stream.qualityValue in 1000..1200)
        val hasDv = DV_REGEX.containsMatchIn(text)
        val hasHdr10 = HDR10_REGEX.containsMatchIn(text) || HDR10PLUS_REGEX.containsMatchIn(text)
        val hasAnyHdr = hasHdr10 || HDR_REGEX.containsMatchIn(text)
        val isSdr = !hasDv && !hasAnyHdr

        return when {
            is4k && isSdr -> 0
            is1080 && isSdr -> 1
            is4k && !hasDv && hasAnyHdr && !hasHdr10 -> 2
            is4k && !hasDv && hasHdr10 -> 3
            is4k && hasDv -> 4
            else -> 5
        }
    }

    fun selectBest(candidates: List<Stream>): Stream? {
        if (candidates.isEmpty()) return null
        val underCap = candidates.filterNot { exceedsFupCap(it) }
        val pool = if (underCap.isNotEmpty()) underCap else candidates
        val bestTier = pool.minOf { priorityTier(it) }
        val tierPool = pool.filter { priorityTier(it) == bestTier }
        return tierPool.maxByOrNull { score(it) }
    }

    /**
     * Returns a stream immediately eligible for Early-Fire Auto-Play (cached HTTP URL, under FUP
     * cap, Tier 0 4K SDR, not blacklisted, and matches the user's active quality bar).
     */
    fun findEarlyFireMatch(candidates: List<Stream>): Stream? {
        if (!JioStbPreferences.fastPlaybackStartEnabled.value) return null
        val directCached = candidates.filter { stream ->
            !stream.isExternal() &&
                stream.getStreamUrl() != null &&
                isCachedOrDirect(stream) &&
                priorityTier(stream) == 0 &&
                !exceedsFupCap(stream) &&
                score(stream) > 0
        }
        if (directCached.isEmpty()) return null

        val profile = JioStbPreferences.streamProfile.value
        val threshold = when (profile) {
            StreamSelectionProfile.BEST_4K_HDR10 -> 1100 // Cached 4K SDR Blu-ray/WEB-DL/Remux
            StreamSelectionProfile.DATA_SAVER_4K -> 1050 // Cached 4K SDR <= 25 GB
            StreamSelectionProfile.BEST_1080P -> 900
        }

        return directCached
            .map { it to score(it) }
            .filter { (_, pts) -> pts >= threshold }
            .maxByOrNull { (_, pts) -> pts }
            ?.first
    }

    private fun buildText(stream: Stream): String = buildString {
        append(stream.name.orEmpty()).append(' ')
        append(stream.title.orEmpty()).append(' ')
        append(stream.description.orEmpty()).append(' ')
        append(stream.behaviorHints?.filename.orEmpty()).append(' ')
        append(stream.quality.orEmpty())
    }
}
