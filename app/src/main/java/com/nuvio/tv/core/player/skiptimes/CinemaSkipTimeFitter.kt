package com.nuvio.tv.core.player.skiptimes

import com.nuvio.tv.core.player.seekpreview.FileSkipEvidence
import com.nuvio.tv.core.player.seekpreview.MediaChapter
import com.nuvio.tv.data.repository.SkipInterval
import kotlin.math.abs

/**
 * Fits Cinema's merged skip intervals (IntroDB / AniSkip / AnimeSkip + player chapters) to the
 * actual playing media file using:
 * 1. Container chapters parsed from MKV Chapters / MP4 Nero `chpl` via [FileSkipEvidence].
 * 2. Container keyframe timestamps (snapping Intro/Recap endings back onto the nearest keyframe).
 * 3. Thumbnail-detected end credits from [CreditsDetector] (automatically supplying or refining
 *    Skip Outro / Movie Credits from black-frame + lettering analysis of the seek thumbnails).
 */
internal object CinemaSkipTimeFitter {
    private val PREVIEW = Regex(
        """(^|\s)(Preview|PV|Sneak\s?Peek|Coming\s?(Up|Soon)|Next\s+(time|on|episode)|Extra|Teaser|Trailer)(?![\s:]+End)(\s|:|$)""",
        RegexOption.IGNORE_CASE
    )
    private val OPENING = Regex(
        """(^|\s)(OP|Opening|Main\s+Titles?|Title\s+Sequence)(?![\s:]+End)(\s|:|$)""",
        RegexOption.IGNORE_CASE
    )
    private val INTRO = Regex(
        """(^|\s)(Intro|Introduction)(?![\s:]+End)(\s|:|$)""",
        RegexOption.IGNORE_CASE
    )
    private val RECAP = Regex(
        """(^|\s)(Re?cap|Sum{1,2}ary|Prev(ious(ly)?)?|(Last|Earlier)(\s\w+)?|Catch[ -]up)(?![\s:]+End)(\s|:|$)""",
        RegexOption.IGNORE_CASE
    )
    private val CREDITS = Regex(
        """(^|\s)(Credits?|ED|Ending|Outro)(?![\s:]+End)(\s|:|$)""",
        RegexOption.IGNORE_CASE
    )

    private const val CHAPTER_SNAP_S = 5.0
    private const val KEYFRAME_SNAP_S = 3.0
    private const val CREDITS_AGREE_S = 60.0

    private const val KIND_OPENING = "opening"
    private const val KIND_RECAP = "recap"
    private const val KIND_ENDING = "ending"
    private const val KIND_MOVIE_CREDITS = "movie-credits"

    fun fit(
        baseIntervals: List<SkipInterval>,
        durationMs: Long,
        movie: Boolean,
        evidence: FileSkipEvidence.Evidence?,
        detectedCredits: SkipInterval?
    ): List<SkipInterval> {
        if (evidence == null && detectedCredits == null) return baseIntervals

        val chapters = evidence?.chapters.orEmpty()
        val keyframesMs = evidence?.keyframesMs
        val namedFromContainer = if (chapters.isNotEmpty() && durationMs > 0L) {
            fromContainerChapters(chapters, durationMs, movie)
        } else {
            emptyList()
        }
        val marks = chapterMarks(chapters)

        val kinds = listOf(KIND_OPENING, KIND_RECAP, KIND_ENDING, KIND_MOVIE_CREDITS)
        val out = ArrayList<SkipInterval>()

        for (kind in kinds) {
            val baseForKind = baseIntervals.firstOrNull { category(it.type) == kind }
            val containerForKind = namedFromContainer.firstOrNull { category(it.type) == kind }

            var chosen = when {
                // Player-native chapters take priority, then MKV/MP4 container named chapters, then DB API
                baseForKind?.provider == "chapters" -> baseForKind
                containerForKind != null -> containerForKind
                baseForKind != null -> snap(baseForKind, kind, marks, keyframesMs, durationMs)
                else -> null
            }

            if ((kind == KIND_ENDING || kind == KIND_MOVIE_CREDITS) &&
                detectedCredits != null &&
                category(detectedCredits.type) == kind
            ) {
                chosen = mergeDetectedCredits(chosen, detectedCredits, durationMs)
            }

            if (chosen != null) out += chosen
        }

        // Preserve any non-categorized intervals (e.g. post-credits scene) and clamp credits before post-credits.
        val scenes = baseIntervals.filter { category(it.type) == null }
        val earliestScene = scenes.minByOrNull { it.startTime }
        val clamped = if (earliestScene != null) {
            out.mapNotNull { seg ->
                val cat = category(seg.type)
                if ((cat == KIND_ENDING || cat == KIND_MOVIE_CREDITS) &&
                    earliestScene.startTime < seg.endTime &&
                    earliestScene.endTime > seg.startTime
                ) {
                    seg.copy(endTime = earliestScene.startTime).takeIf { it.endTime > it.startTime }
                } else seg
            }
        } else {
            out
        }

        return (clamped + scenes).sortedBy { it.startTime }
    }

    private fun category(type: String): String? = when (type.lowercase()) {
        "intro", "op", "opening" -> KIND_OPENING
        "recap" -> KIND_RECAP
        "outro", "ed", "ending" -> KIND_ENDING
        "movie-credits", "credits" -> KIND_MOVIE_CREDITS
        else -> null
    }

    private fun fromContainerChapters(
        chapters: List<MediaChapter>,
        durationMs: Long,
        movie: Boolean
    ): List<SkipInterval> {
        val found = LinkedHashMap<String, SkipInterval>()
        val namedOpening = !movie && chapters.any { OPENING.containsMatchIn(it.title) && !PREVIEW.containsMatchIn(it.title) }
        val durationSec = durationMs / 1000.0
        chapters.forEachIndexed { i, chapter ->
            val title = chapter.title
            if (title.isBlank() || PREVIEW.containsMatchIn(title)) return@forEachIndexed
            val type = when {
                movie -> if (CREDITS.containsMatchIn(title)) "movie-credits" else null
                OPENING.containsMatchIn(title) -> "intro"
                INTRO.containsMatchIn(title) -> if (namedOpening) null else "intro"
                RECAP.containsMatchIn(title) -> "recap"
                CREDITS.containsMatchIn(title) -> "outro"
                else -> null
            } ?: return@forEachIndexed
            val kind = category(type) ?: return@forEachIndexed
            if (kind in found) return@forEachIndexed
            val endMs = (chapter.endMs ?: chapters.getOrNull(i + 1)?.startMs ?: durationMs).coerceAtMost(durationMs)
            val startSec = chapter.startMs / 1000.0
            val endSec = endMs / 1000.0
            val length = endSec - startSec
            val lengthOk = when (kind) {
                KIND_OPENING -> length in 10.0..180.0
                KIND_RECAP -> length in 5.0..240.0
                KIND_ENDING -> length in 10.0..600.0
                else -> length in 10.0..1200.0
            }
            if (lengthOk && startSec >= 0.0 && endSec <= durationSec + 1.0 && endSec > startSec) {
                found[kind] = SkipInterval(startSec, endSec, type, "chapters")
            }
        }
        return found.values.toList()
    }

    private fun chapterMarks(chapters: List<MediaChapter>): DoubleArray =
        chapters.map { it.startMs / 1000.0 }.filter { it > 0.5 }.distinct().sorted().toDoubleArray()

    private fun snap(
        interval: SkipInterval,
        kind: String,
        marks: DoubleArray,
        keyframesMs: LongArray?,
        durationMs: Long
    ): SkipInterval {
        val length = if (durationMs > 0L) durationMs / 1000.0 else Double.MAX_VALUE
        fun onChapter(edge: Double): Double? = nearest(marks, edge)?.takeIf { abs(it - edge) <= CHAPTER_SNAP_S }
        val start = onChapter(interval.startTime) ?: interval.startTime
        var end = interval.endTime
        if (end.isFinite() && end < length) {
            val chapterEnd = onChapter(end)
            end = when {
                chapterEnd != null -> chapterEnd
                (kind == KIND_OPENING || kind == KIND_RECAP) && keyframesMs != null ->
                    keyframeAtOrBefore(keyframesMs, end)?.takeIf { end - it <= KEYFRAME_SNAP_S } ?: end
                else -> end
            }
        }
        if (end <= start) return interval
        return if (start == interval.startTime && end == interval.endTime) interval
        else interval.copy(startTime = start, endTime = end)
    }

    private fun mergeDetectedCredits(
        existing: SkipInterval?,
        found: SkipInterval,
        durationMs: Long
    ): SkipInterval {
        if (existing == null) return found
        if (existing.provider == "chapters") return existing
        if (abs(found.startTime - existing.startTime) > CREDITS_AGREE_S) return existing
        val fileEnd = if (durationMs > 0L) durationMs / 1000.0 else Double.MAX_VALUE
        val end = if (existing.endTime > fileEnd || abs(found.endTime - existing.endTime) <= CREDITS_AGREE_S) {
            found.endTime
        } else {
            existing.endTime
        }
        return existing.copy(startTime = found.startTime, endTime = maxOf(end, found.startTime + 1.0))
    }

    private fun nearest(sorted: DoubleArray, value: Double): Double? {
        if (sorted.isEmpty()) return null
        var lo = 0
        var hi = sorted.size - 1
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (sorted[mid] < value) lo = mid + 1 else hi = mid
        }
        val after = sorted[lo]
        val before = if (lo > 0) sorted[lo - 1] else after
        return if (abs(before - value) <= abs(after - value)) before else after
    }

    private fun keyframeAtOrBefore(keyframesMs: LongArray, seconds: Double): Double? {
        val target = (seconds * 1000.0).toLong()
        var lo = 0
        var hi = keyframesMs.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (keyframesMs[mid] <= target) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return if (found < 0) null else keyframesMs[found] / 1000.0
    }
}
