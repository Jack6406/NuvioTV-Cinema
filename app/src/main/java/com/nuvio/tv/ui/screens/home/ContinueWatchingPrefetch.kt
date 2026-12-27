package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.core.streams.StreamPrefetcher

/**
 * Continue Watching cards skip the details page and open playback/streams directly, so the
 * details-page prefetch never runs for them. Warm the top CW item on Home load or focus dwell.
 */
fun dagger.Lazy<StreamPrefetcher>.prefetchContinueWatchingItem(
    item: ContinueWatchingItem?,
    immediate: Boolean = false
) {
    when (item) {
        is ContinueWatchingItem.InProgress -> {
            if (immediate) {
                get().prefetchOnOpen(
                    type = item.progress.contentType,
                    videoId = item.progress.videoId,
                    season = item.progress.season,
                    episode = item.progress.episode
                )
            } else {
                get().prefetchAfterDwell(
                    type = item.progress.contentType,
                    videoId = item.progress.videoId,
                    season = item.progress.season,
                    episode = item.progress.episode
                )
            }
        }
        is ContinueWatchingItem.NextUp -> {
            if (immediate) {
                get().prefetchOnOpen(
                    type = item.info.contentType,
                    videoId = item.info.videoId,
                    season = item.info.season,
                    episode = item.info.episode
                )
            } else {
                get().prefetchAfterDwell(
                    type = item.info.contentType,
                    videoId = item.info.videoId,
                    season = item.info.season,
                    episode = item.info.episode
                )
            }
        }
        null -> Unit
    }
}
