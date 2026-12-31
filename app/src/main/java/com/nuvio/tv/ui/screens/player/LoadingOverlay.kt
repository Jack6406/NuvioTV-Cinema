package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.ui.theme.NuvioMotion

import com.nuvio.tv.ui.theme.NuvioTheme

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.domain.model.StreamBadge
import com.nuvio.tv.ui.components.MonochromeStreamBadgesRow
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R

@Composable
fun LoadingOverlay(
    visible: Boolean,
    backdropUrl: String?,
    logoUrl: String?,
    title: String? = null,
    message: String? = null,
    progress: Float? = null,
    /** The source being selected or tried, shown under the message. */
    source: String? = null,
    /** Matched custom StreamBadge items for the selected stream. */
    badges: List<StreamBadge> = emptyList(),
    /** True when the selected stream is an uncached TorBox link. */
    isUncachedTorBox: Boolean = false,
    modifier: Modifier = Modifier
) {
    var logoLoadFailed by remember(logoUrl) { mutableStateOf(false) }
    val showLogo = !logoUrl.isNullOrBlank() && !logoLoadFailed

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(250)),
        exit = fadeOut(animationSpec = tween(200)),
        modifier = modifier
    ) {
        val context = LocalContext.current
        val logoAlpha by animateFloatAsState(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 700, delayMillis = 400, easing = LinearEasing),
            label = "loadingLogoAlpha"
        )
        val infiniteTransition = rememberInfiniteTransition(label = "loadingLogoPulse")
        val logoScale by infiniteTransition.animateFloat(
            initialValue = 1f,
            targetValue = 1.04f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2000, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "loadingLogoScale"
        )
        val backdropRequest = remember(context, backdropUrl) {
            backdropUrl?.takeIf { it.isNotBlank() }?.let { url ->
                ImageRequest.Builder(context)
                    .data(url)
                    .crossfade(true)
                    .build()
            }
        }
        val logoRequest = remember(context, logoUrl) {
            logoUrl?.takeIf { it.isNotBlank() }?.let { url ->
                ImageRequest.Builder(context)
                    .data(url)
                    .crossfade(true)
                    .build()
            }
        }
        val overlayBrush = remember {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0f to Color(0x4D000000),
                    0.35f to Color(0x99000000),
                    0.7f to Color(0xCC000000),
                    1f to Color(0xE6000000)
                )
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            if (backdropRequest != null) {
                AsyncImage(
                    model = backdropRequest,
                    contentDescription = stringResource(R.string.cd_loading_backdrop),
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopEnd
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(overlayBrush)
            )

            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = NuvioTheme.spacing.xl)
                ) {
                    if (showLogo) {
                        val isLogoFillActive = progress != null
                        val targetFill = (progress ?: 0f).coerceIn(0f, 1f)
                        val animatedFill by animateFloatAsState(
                            targetValue = targetFill,
                            // When completing (target ≈ 1.0), animate faster so the
                            // fill finishes before the overlay's 200ms fade-out;
                            // otherwise use the smoother 400ms tween for buffering.
                            animationSpec = tween(
                                durationMillis = if (targetFill >= 0.999f) 160 else 400,
                                easing = LinearEasing
                            ),
                            label = "loadingLogoFill"
                        )
                        Box(
                            modifier = Modifier
                                .width(320.dp)
                                .height(180.dp)
                        ) {
                            // Base layer: semi-transparent logo (always visible).
                            // When the fill effect is active we hold a steady low
                            // alpha; otherwise fall back to the original fade+pulse.
                            AsyncImage(
                                model = logoRequest,
                                contentDescription = stringResource(R.string.cd_loading_logo),
                                onError = { logoLoadFailed = true },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        alpha = if (isLogoFillActive) 0.25f else logoAlpha
                                        if (!isLogoFillActive) {
                                            scaleX = logoScale
                                            scaleY = logoScale
                                        }
                                    },
                                contentScale = ContentScale.Fit
                            )
                            // Foreground layer: full-alpha logo clipped from left
                            // to right by progress, giving the illusion that the
                            // base logo is filling up as buffering proceeds.
                            if (isLogoFillActive) {
                                AsyncImage(
                                    model = logoRequest,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .drawWithContent {
                                            val clipWidth = size.width * animatedFill
                                            if (clipWidth > 0f) {
                                                clipRect(right = clipWidth) {
                                                    this@drawWithContent.drawContent()
                                                }
                                            }
                                        },
                                    contentScale = ContentScale.Fit
                                )
                            }
                        }
                    } else if (!title.isNullOrBlank()) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            modifier = Modifier
                                .padding(horizontal = NuvioTheme.spacing.xl)
                                .graphicsLayer {
                                    alpha = logoAlpha
                                    scaleX = logoScale
                                    scaleY = logoScale
                                }
                        )
                    } else {
                        Spacer(modifier = Modifier.size(180.dp))
                    }

                    val showHorizontalBar = progress != null && !showLogo
                    if (showHorizontalBar) {
                            Spacer(modifier = Modifier.height(10.dp))
                            val animatedProgress by animateFloatAsState(
                                targetValue = progress.coerceIn(0f, 1f),
                                animationSpec = tween(durationMillis = NuvioMotion.tokens.durations.overlay),
                                label = "loadingProgress"
                            )
                            Box(
                                modifier = Modifier
                                    .width(240.dp)
                                    .height(NuvioTheme.spacing.xs)
                                    .background(
                                        color = Color.White.copy(alpha = 0.2f),
                                        shape = RoundedCornerShape(NuvioTheme.radii.xxs)
                                    )
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(animatedProgress)
                                        .height(NuvioTheme.spacing.xs)
                                        .background(
                                            color = Color.White.copy(alpha = 0.85f),
                                            shape = RoundedCornerShape(NuvioTheme.radii.xxs)
                                        )
                                )
                            }
                    }
                }
            }

            val showUncached = isUncachedTorBox || com.nuvio.tv.core.streams.StreamPrefetcher.isUncachedTorBoxText(source)
            if (badges.isNotEmpty() || !source.isNullOrBlank() || showUncached || !message.isNullOrBlank()) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = NuvioTheme.spacing.xl, vertical = 36.dp)
                ) {
                    if (badges.isNotEmpty() || !source.isNullOrBlank() || showUncached) {
                        LoadingLinkBadgesRow(
                            source = source.orEmpty(),
                            badges = badges,
                            showUncachedTorBox = showUncached
                        )
                    }
                    if (!message.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Crossfade(
                            targetState = message.takeIf { it.isNotBlank() },
                            animationSpec = tween(durationMillis = 260),
                            label = "loadingMessageCrossfade"
                        ) { loadingMessage ->
                            if (loadingMessage != null) {
                                Text(
                                    text = loadingMessage,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White.copy(alpha = 0.72f),
                                    textAlign = TextAlign.Center,
                                    maxLines = 2
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LoadingLinkBadgesRow(
    source: String,
    badges: List<StreamBadge> = emptyList(),
    showUncachedTorBox: Boolean = false
) {
    val fallbackLabels = remember(source, badges) {
        if (badges.isNotEmpty()) emptyList() else parseLoadingSourceBadges(source)
    }
    if (badges.isEmpty() && fallbackLabels.isEmpty() && !showUncachedTorBox) return
    MonochromeStreamBadgesRow(
        badges = badges,
        fallbackLabels = fallbackLabels,
        centered = true,
        showUncachedTorBox = showUncachedTorBox
    )
}

private val LO_RX_4K = Regex("""\b(2160P|4K|UHD)\b""")
private val LO_RX_1080 = Regex("""\b1080P\b""")
private val LO_RX_720 = Regex("""\b720P\b""")
private val LO_RX_DV = Regex("""\b(DOLBY\s*VISION|DOVI|DV)\b""")
private val LO_RX_HDR10_ANY = Regex("""HDR10\+|HDR10""")
private val LO_RX_HDR10_PLUS = Regex("""HDR10\+""")
private val LO_RX_HDR = Regex("""\bHDR10\b|\bHDR\b""")
private val LO_RX_ATMOS = Regex("""\bATMOS\b""")
private val LO_RX_TRUEHD = Regex("""\bTRUEHD\b""")
private val LO_RX_DTSHD = Regex("""DTS[-\s.]?(HD|X)""")
private val LO_RX_DDP = Regex("""\b(DDP|DD\+|EAC3|E-AC-3)\b""")
private val LO_RX_REMUX = Regex("""\bREMUX\b""")
private val LO_RX_BLURAY = Regex("""\b(BLURAY|BLU-RAY|BDRIP|BRRIP)\b""")
private val LO_RX_WEB = Regex("""\b(WEB-DL|WEBDL|WEBRIP|WEB)\b""")
private val LO_RX_HEVC = Regex("""\b(HEVC|H\.?265|X265)\b""")
private val LO_RX_AV1 = Regex("""\bAV1\b""")
private val LO_RX_SIZE = Regex("""\b(\d+(?:\.\d+)?\s*(?:GB|MB))\b""")

private fun parseLoadingSourceBadges(raw: String): List<String> {
    if (raw.isBlank()) return emptyList()
    val upper = raw.uppercase(java.util.Locale.US)
    val out = ArrayList<String>(6)
    when {
        LO_RX_4K.containsMatchIn(upper) -> out += "4K"
        LO_RX_1080.containsMatchIn(upper) -> out += "1080p"
        LO_RX_720.containsMatchIn(upper) -> out += "720p"
    }
    when {
        LO_RX_DV.containsMatchIn(upper) && LO_RX_HDR10_ANY.containsMatchIn(upper) -> out += "DV · HDR10"
        LO_RX_DV.containsMatchIn(upper) -> out += "Dolby Vision"
        LO_RX_HDR10_PLUS.containsMatchIn(upper) -> out += "HDR10+"
        LO_RX_HDR.containsMatchIn(upper) -> out += "HDR10"
    }
    when {
        LO_RX_ATMOS.containsMatchIn(upper) -> out += "Atmos"
        LO_RX_TRUEHD.containsMatchIn(upper) -> out += "TrueHD"
        LO_RX_DTSHD.containsMatchIn(upper) -> out += "DTS-HD"
        LO_RX_DDP.containsMatchIn(upper) -> out += "DD+"
    }
    when {
        LO_RX_REMUX.containsMatchIn(upper) -> out += "REMUX"
        LO_RX_BLURAY.containsMatchIn(upper) -> out += "BluRay"
        LO_RX_WEB.containsMatchIn(upper) -> out += "WEB-DL"
    }
    when {
        LO_RX_HEVC.containsMatchIn(upper) -> out += "HEVC"
        LO_RX_AV1.containsMatchIn(upper) -> out += "AV1"
    }
    when {
        upper.contains("TB") || upper.contains("TORBOX") -> out += "TorBox"
        upper.contains("[RD") || upper.contains("REALDEBRID") || upper.contains("REAL-DEBRID") -> out += "RD"
        upper.contains("[AD") || upper.contains("ALLDEBRID") -> out += "AD"
        upper.contains("[PM") || upper.contains("PREMIUMIZE") -> out += "PM"
    }
    LO_RX_SIZE.find(upper)?.let { m ->
        out += m.groupValues[1].replace(" ", "")
    }
    return out.take(6)
}
