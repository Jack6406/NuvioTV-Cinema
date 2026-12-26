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
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.ui.components.LoadingIndicator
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

                    if (!source.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(18.dp))
                        LoadingLinkBadgesRow(source = source)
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
                    val showHorizontalBar = progress != null && !showLogo
                    if (showHorizontalBar) {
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
    }
}

/** The app-launch spinner: eight white spokes that fade, turning in 15 degree steps, 24 times a second. */
@Composable
private fun LaunchSpinner(modifier: Modifier = Modifier) {
    val screenHeight = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp
    val side = (screenHeight * 64f / 1080f).coerceAtLeast(44f).dp
    val turn = rememberInfiniteTransition(label = "launchSpinner").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 1000, easing = LinearEasing)),
        label = "launchSpinnerTurn"
    )
    androidx.compose.foundation.Canvas(modifier = modifier.size(side)) {
        val radius = size.width / 2f
        val stroke = radius * 0.24f
        val step = kotlin.math.floor(turn.value * 24f) * 15f
        rotate(step, pivot = center) {
            repeat(8) { index ->
                val light = (index + 1) / 8f
                val alpha = (38 + 217 * light * light) / 255f
                val angle = Math.toRadians((index * 45.0) - 90.0)
                val dx = kotlin.math.cos(angle).toFloat()
                val dy = kotlin.math.sin(angle).toFloat()
                drawLine(
                    color = Color.White.copy(alpha = alpha),
                    start = androidx.compose.ui.geometry.Offset(center.x + dx * radius * 0.5f, center.y + dy * radius * 0.5f),
                    end = androidx.compose.ui.geometry.Offset(center.x + dx * radius * 0.88f, center.y + dy * radius * 0.88f),
                    strokeWidth = stroke,
                    cap = androidx.compose.ui.graphics.StrokeCap.Round
                )
            }
        }
    }
}
        }
    }

@Composable
private fun LoadingLinkBadgesRow(source: String) {
    val badges = remember(source) { parseLoadingSourceBadges(source) }
    if (badges.isEmpty()) return
    androidx.compose.foundation.layout.Row(
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        badges.forEach { (label, tint) ->
            val shape = RoundedCornerShape(8.dp)
            Box(
                modifier = Modifier
                    .background(
                        color = tint.copy(alpha = 0.22f),
                        shape = shape
                    )
                    .border(
                        width = 0.75.dp,
                        color = tint.copy(alpha = 0.55f),
                        shape = shape
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.95f),
                    maxLines = 1
                )
            }
        }
    }
}

private fun parseLoadingSourceBadges(raw: String): List<Pair<String, Color>> {
    val upper = raw.uppercase(java.util.Locale.US)
    val out = mutableListOf<Pair<String, Color>>()
    when {
        Regex("""\b(2160P|4K|UHD)\b""").containsMatchIn(upper) -> out += "4K" to Color(0xFFF5C518)
        Regex("""\b1080P\b""").containsMatchIn(upper) -> out += "1080p" to Color(0xFF60A5FA)
        Regex("""\b720P\b""").containsMatchIn(upper) -> out += "720p" to Color(0xFF94A3B8)
    }
    when {
        Regex("""\b(DOLBY\s*VISION|DOVI|DV)\b""").containsMatchIn(upper) &&
            Regex("""HDR10\+|HDR10""").containsMatchIn(upper) -> out += "DV · HDR10" to Color(0xFFA855F7)
        Regex("""\b(DOLBY\s*VISION|DOVI|DV)\b""").containsMatchIn(upper) -> out += "Dolby Vision" to Color(0xFFA855F7)
        Regex("""HDR10\+""").containsMatchIn(upper) -> out += "HDR10+" to Color(0xFFFB923C)
        Regex("""\bHDR10\b|\bHDR\b""").containsMatchIn(upper) -> out += "HDR10" to Color(0xFFFB923C)
    }
    when {
        Regex("""\bATMOS\b""").containsMatchIn(upper) -> out += "Atmos" to Color(0xFF38BDF8)
        Regex("""\bTRUEHD\b""").containsMatchIn(upper) -> out += "TrueHD" to Color(0xFF38BDF8)
        Regex("""DTS[-\s.]?(HD|X)""").containsMatchIn(upper) -> out += "DTS-HD" to Color(0xFF38BDF8)
        Regex("""\b(DDP|DD\+|EAC3|E-AC-3)\b""").containsMatchIn(upper) -> out += "DD+" to Color(0xFF38BDF8)
    }
    when {
        Regex("""\bREMUX\b""").containsMatchIn(upper) -> out += "REMUX" to Color(0xFF34D399)
        Regex("""\b(BLURAY|BLU-RAY|BDRIP|BRRIP)\b""").containsMatchIn(upper) -> out += "BluRay" to Color(0xFF34D399)
        Regex("""\b(WEB-DL|WEBDL|WEBRIP|WEB)\b""").containsMatchIn(upper) -> out += "WEB-DL" to Color(0xFF34D399)
    }
    when {
        Regex("""\b(HEVC|H\.?265|X265)\b""").containsMatchIn(upper) -> out += "HEVC" to Color(0xFFCBD5E1)
        Regex("""\bAV1\b""").containsMatchIn(upper) -> out += "AV1" to Color(0xFFCBD5E1)
    }
    when {
        upper.contains("TB") || upper.contains("TORBOX") -> out += "TorBox" to Color(0xFF22C55E)
        upper.contains("[RD") || upper.contains("REALDEBRID") || upper.contains("REAL-DEBRID") -> out += "RD" to Color(0xFF22C55E)
        upper.contains("[AD") || upper.contains("ALLDEBRID") -> out += "AD" to Color(0xFF22C55E)
        upper.contains("[PM") || upper.contains("PREMIUMIZE") -> out += "PM" to Color(0xFF22C55E)
    }
    Regex("""\b(\d+(?:\.\d+)?\s*(?:GB|MB))\b""").find(upper)?.let { m ->
        out += m.groupValues[1].replace(" ", "") to Color(0xFF94A3B8)
    }
    return out.take(6)
}
