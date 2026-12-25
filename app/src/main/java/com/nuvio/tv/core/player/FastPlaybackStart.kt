package com.nuvio.tv.core.player

import com.nuvio.tv.ui.screens.settings.MemoryBudget

/**
 * Sub-2-Second Pipeline fast-start buffer override:
 * Begins playback once 500 ms of media is buffered on 2 GB+ devices (or 1,000 ms on 1 GB low-RAM
 * devices), while preserving Cinema's full steady-state min/max buffer and rebuffer protection.
 */
object FastPlaybackStart {
    const val START_BUFFER_MS = 500
    const val START_BUFFER_LOW_RAM_MS = 1_000

    fun isEnabled(): Boolean = JioStbPreferences.fastPlaybackStartEnabled.value

    fun effectiveStartBufferMs(): Int =
        if (MemoryBudget.isLowRamTier) START_BUFFER_LOW_RAM_MS else START_BUFFER_MS

    fun startBufferMs(configuredMs: Int): Int =
        if (isEnabled()) {
            configuredMs.coerceAtMost(effectiveStartBufferMs())
        } else {
            configuredMs
        }
}
