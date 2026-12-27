package com.nuvio.tv.ui.screens.player

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.nuvio.tv.core.player.seekpreview.SeekThumbnailEngine
import com.nuvio.tv.core.player.seekpreview.SeekThumbnailSource
import com.nuvio.tv.ui.screens.home.cinema.cinemaText
import com.nuvio.tv.ui.theme.CinemaGlyphs
import com.nuvio.tv.ui.theme.CinemaTokens
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.roundToInt

// Local file decoder guard (non-HTTP sources).
private val previewDecoder = Mutex()

@Composable
internal fun CinemaScrubPreview(viewModel: PlayerViewModel, position: Long, progress: Float, visible: Boolean = true) {
    val context = LocalContext.current.applicationContext
    val controller = viewModel.controller
    val player by viewModel.uiState.collectAsState()
    val url = controller.getCurrentStreamUrl()
    val uri = remember(url) { Uri.parse(url) }
    val target = rememberUpdatedState(player.pendingPreviewSeekPosition ?: position)
    val pending = player.pendingPreviewSeekPosition != null
    val remote = uri.scheme == "http" || uri.scheme == "https"
    val protected = controller.currentClearKeys != null
    var localFrame by remember(url) { mutableStateOf<Bitmap?>(null) }
    val canDecode = !protected && url.isNotBlank()

    // Shared Echo SeekThumbnailEngine owned by PlayerRuntimeController so scrub preview
    // and background CreditsDetector never duplicate MediaCodec slots or MKV index reads.
    val echoEngine = remember(url) {
        controller.getOrCreateSharedSeekEngine(url, viewModel.getCurrentHeaders())
    }

    // Point Echo engine at the active stream only after loading finishes so it never competes with playback init.
    LaunchedEffect(echoEngine, url, canDecode, remote, player.isTorrentStream, player.showLoadingOverlay) {
        if (!remote || !canDecode || player.showLoadingOverlay) {
            if (!remote || !canDecode) runCatching { echoEngine.setSources(emptyList()) }
            return@LaunchedEffect
        }
        runCatching {
            val headers = PlayerPlaybackNetworking.resolvePlaybackHeadersForUrl(url, viewModel.getCurrentHeaders())
            val source = SeekThumbnailSource.from(
                url = url,
                headers = headers,
                isTorrent = player.isTorrentStream,
                isLive = false,
                mimeType = controller.currentStreamMimeType
            )
            echoEngine.titleKey = controller.currentVideoId ?: controller.contentId
            echoEngine.setSources(listOfNotNull(source))
            if (source != null) {
                echoEngine.prepare()
            }
        }
    }

    // Keep duration & buffering state in sync so thumbnails never compete with rebuffering.
    val playbackDurationMs = controller.currentPlaybackDurationMs()
    LaunchedEffect(echoEngine, playbackDurationMs, player.isBuffering) {
        if (playbackDurationMs > 0L) echoEngine.playerDurationMs = playbackDurationMs
        echoEngine.playerBuffering = player.isBuffering
    }

    // Warm nearby keyframes when controls become visible; request exact target while scrubbing.
    LaunchedEffect(echoEngine, visible, pending, remote, canDecode) {
        controller.isUserActivelyScrubbing = visible && pending
        if (!remote || !canDecode) return@LaunchedEffect
        if (!visible) {
            echoEngine.stopScrubbing()
            return@LaunchedEffect
        }
        echoEngine.playerPositionMs = position.coerceAtLeast(0L)
        if (!pending) {
            echoEngine.warm(position.coerceAtLeast(0L))
        }
        var lastRequested = -1L
        snapshotFlow { target.value.coerceAtLeast(0L) to pending }.conflate().collect { (posMs, isScrubbing) ->
            val dir = when {
                lastRequested < 0L -> 0
                posMs > lastRequested -> 1
                posMs < lastRequested -> -1
                else -> 0
            }
            if (isScrubbing || lastRequested < 0L || kotlin.math.abs(posMs - lastRequested) >= 1500L) {
                echoEngine.request(posMs, dir)
                lastRequested = posMs
            }
        }
    }

    val echoThumbnail by echoEngine.thumbnail.collectAsState()

    // Fallback surface capture: only run for local streams or paused fallback when Echo has no frame yet,
    // avoiding 12.5 FPS PixelCopy overhead while controls are open during active 4K playback.
    LaunchedEffect(url, pending, player.isBuffering, protected, visible, remote, player.isPlaying) {
        if (!visible || pending || protected || player.isBuffering) return@LaunchedEffect
        if (remote && (player.isPlaying || echoThumbnail != null)) return@LaunchedEffect
        val handler = Handler(Looper.getMainLooper())
        var spare: Bitmap? = null
        try {
            while (isActive) {
                delay(if (remote) 250 else 120)
                if (remote && echoThumbnail != null) break
                val actual = controller.currentPlaybackPositionMs() ?: continue
                if (kotlin.math.abs(actual - target.value) > 2000L) continue
                val surface = (controller.mpvView ?: controller.exoPlayerView?.videoSurfaceView) as? SurfaceView
                    ?: return@LaunchedEffect
                if (!surface.holder.surface.isValid) continue
                val output = spare ?: Bitmap.createBitmap(320, 180, Bitmap.Config.RGB_565)
                val copied = CompletableDeferred<Boolean>()
                try {
                    PixelCopy.request(surface, output, { copied.complete(it == PixelCopy.SUCCESS) }, handler)
                } catch (_: IllegalArgumentException) {
                    continue
                }
                if (copied.await()) {
                    spare = localFrame
                    localFrame = output
                    if (!player.isPlaying) break
                } else spare = output
            }
        } finally {
            runCatching { spare?.recycle() }
        }
    }

    // Local content:// or file:// streams use MediaMetadataRetriever.
    LaunchedEffect(url, pending, canDecode, remote) {
        if (pending || !canDecode) localFrame = null
        if (!pending || !canDecode || remote) return@LaunchedEffect
        if (Build.VERSION.SDK_INT < 27) return@LaunchedEffect
        try {
            withContext(Dispatchers.IO) {
                previewDecoder.withLock {
                    val decoder = MediaMetadataRetriever()
                    try {
                        when (uri.scheme) {
                            "content", "file" -> decoder.setDataSource(context, uri)
                            null -> decoder.setDataSource(url)
                            else -> return@withLock
                        }
                        snapshotFlow { target.value.coerceAtLeast(0L) }.conflate().collect { millis ->
                            ensureActive()
                            val image = decoder.getScaledFrameAtTime(
                                millis * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 400, 225
                            )
                            withContext(Dispatchers.Main.immediate) { localFrame = image }
                            delay(60)
                        }
                    } finally {
                        decoder.release()
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Non-seekable local sources retain the time label.
        }
    }

    val displayBitmap: Bitmap? = when {
        remote && pending -> echoThumbnail?.bitmap ?: localFrame
        remote -> echoThumbnail?.bitmap ?: localFrame
        else -> localFrame
    }

    val shape = RoundedCornerShape(12.5.dp)
    val fade = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(visible) { if (visible) fade.animateTo(1f, CinemaTokens.libraryFade) else fade.snapTo(0f) }
    Box(
        Modifier.layout { measurable, constraints ->
            val w = minOf(200.dp.roundToPx(), constraints.maxWidth)
            val h = (w * 9f / 16f).roundToInt()
            val preview = measurable.measure(Constraints.fixed(w, h))
            val x = (constraints.maxWidth * progress - w / 2f).roundToInt().coerceIn(0, constraints.maxWidth - w)
            layout(constraints.maxWidth, 0) { preview.place(x, -h - 12.dp.roundToPx()) }
        }.graphicsLayer { alpha = fade.value }
            .clip(shape).background(CinemaTokens.GlassPanelFallback)
            .border(0.5.dp, Color.White.copy(alpha = 0.14f), shape),
        contentAlignment = Alignment.Center
    ) {
        Icon(CinemaGlyphs.Film, null, Modifier.size(24.dp), tint = CinemaTokens.TextSecondary)
        displayBitmap?.let { bitmap ->
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize().background(Color.Black),
                contentScale = ContentScale.Crop
            )
        }
        Text(
            text = formatTime(target.value),
            color = Color.White,
            style = cinemaText(11f, 15f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 5.dp)
                .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(5.dp))
                .padding(horizontal = 6.dp, vertical = 1.dp)
        )
    }
}
