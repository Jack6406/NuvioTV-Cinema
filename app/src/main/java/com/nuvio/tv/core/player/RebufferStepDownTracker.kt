package com.nuvio.tv.core.player

import android.os.SystemClock

/**
 * Rolling 30-minute tracker for playback buffering stalls (excluding manual seeks).
 * Triggers a single step-down to the next smaller cached stream once 5 stalls occur.
 */
class RebufferStepDownTracker(
    private val thresholdCount: Int = 5,
    private val windowMs: Long = 30L * 60L * 1000L
) {
    private val stallTimestampsMs = ArrayDeque<Long>()
    private var triggeredForCurrentStream = false

    fun reset() {
        stallTimestampsMs.clear()
        triggeredForCurrentStream = false
    }

    /** Returns true exactly once when the stall threshold is reached inside the rolling window. */
    fun recordStall(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Boolean {
        if (triggeredForCurrentStream) return false
        val cutoff = nowElapsedMs - windowMs
        while (stallTimestampsMs.isNotEmpty() && stallTimestampsMs.first() < cutoff) {
            stallTimestampsMs.removeFirst()
        }
        stallTimestampsMs.addLast(nowElapsedMs)
        if (stallTimestampsMs.size >= thresholdCount) {
            triggeredForCurrentStream = true
            return true
        }
        return false
    }

    fun currentCount(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Int {
        val cutoff = nowElapsedMs - windowMs
        while (stallTimestampsMs.isNotEmpty() && stallTimestampsMs.first() < cutoff) {
            stallTimestampsMs.removeFirst()
        }
        return stallTimestampsMs.size
    }
}
