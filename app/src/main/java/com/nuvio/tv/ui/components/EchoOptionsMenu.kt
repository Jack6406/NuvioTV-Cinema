package com.nuvio.tv.ui.components

import android.view.KeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nuvio.tv.R
import kotlinx.coroutines.delay
import java.util.Locale

data class EchoMenuOption(
    val label: String,
    val enabled: Boolean = true,
    val onClick: () -> Unit
)

private val EchoCardShape = RoundedCornerShape(16.dp)
private val EchoPillShape = RoundedCornerShape(999.dp)

/**
 * Port of Nuvio Echo's side-by-side hold menu:
 * Left 16:9 frosted preview card (artwork + frosted bottom bar with ClearLogo & ratings)
 * + Right floating frosted dark-glass action list with icon rows, chevrons, and bright focus pill.
 */
@Composable
fun EchoOptionsMenu(
    title: String,
    options: List<EchoMenuOption>,
    onDismiss: () -> Unit,
    image: String? = null,
    logoUrl: String? = null,
    imdbRating: Double? = null,
    letterboxdRating: Double? = null,
    rottenTomatoesRating: Double? = null,
    isSeries: Boolean = false,
    initialIndex: Int = 0,
    contentKey: Any? = null
) {
    val (accent, _) = rememberDynamicFrostedColors(image)
    val glassFill = remember(accent) {
        Brush.verticalGradient(
            colors = listOf(
                lerp(Color(0xE8101624), accent, 0.14f),
                lerp(Color(0xF00B101C), accent, 0.08f)
            )
        )
    }
    val glassBorder = remember(accent) {
        lerp(Color.White.copy(alpha = 0.24f), accent.copy(alpha = 0.55f), 0.22f)
    }
    val popScale = remember(contentKey ?: title) { Animatable(0.94f) }
    val popAlpha = remember(contentKey ?: title) { Animatable(0f) }
    LaunchedEffect(contentKey ?: title) {
        popScale.animateTo(1f, tween(180, easing = FastOutSlowInEasing))
    }
    LaunchedEffect(contentKey ?: title) {
        popAlpha.animateTo(1f, tween(140, easing = FastOutSlowInEasing))
    }

    // Guard against stray key-up from the long-press Select that opened this dialog
    var readyForInput by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(220)
        readyForInput = true
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.54f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = popScale.value
                        scaleY = popScale.value
                        alpha = popAlpha.value
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                if (!image.isNullOrBlank()) {
                    val context = LocalContext.current
                    val adaptiveTintBase = Color(0xD8121722)
                    val adaptiveCaptionBrush = remember(accent) {
                        Brush.horizontalGradient(
                            colors = listOf(
                                adaptiveTintBase.copy(alpha = 0.90f),
                                lerp(adaptiveTintBase, accent, 0.22f).copy(alpha = 0.84f)
                            )
                        )
                    }
                    Column(
                        modifier = Modifier
                            .width(284.dp)
                            .clip(EchoCardShape)
                            .background(glassFill)
                            .border(1.dp, glassBorder, EchoCardShape)
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                        ) {
                            AsyncImage(
                                model = remember(image) {
                                    ImageRequest.Builder(context)
                                        .data(image)
                                        .crossfade(true)
                                        .build()
                                },
                                contentDescription = title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            0.48f to Color.Transparent,
                                            1f to adaptiveTintBase.copy(alpha = 0.82f)
                                        )
                                    )
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(0.75.dp)
                                .background(Color.White.copy(alpha = 0.16f))
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(adaptiveCaptionBrush)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            var logoFailed by remember(logoUrl) { mutableStateOf(false) }
                            if (!logoUrl.isNullOrBlank() && !logoFailed) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 6.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    AsyncImage(
                                        model = remember(logoUrl) {
                                            ImageRequest.Builder(context)
                                                .data(logoUrl)
                                                .crossfade(150)
                                                .build()
                                        },
                                        contentDescription = title,
                                        contentScale = ContentScale.Fit,
                                        alignment = Alignment.CenterStart,
                                        onError = { logoFailed = true },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(38.dp)
                                    )
                                }
                            } else {
                                Text(
                                    text = title,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            val hasRatings = (imdbRating != null && imdbRating > 0.0) ||
                                (!isSeries && letterboxdRating != null && letterboxdRating > 0.0) ||
                                (isSeries && rottenTomatoesRating != null && rottenTomatoesRating > 0.0)
                            if (hasRatings) {
                                Column(
                                    horizontalAlignment = Alignment.End,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    imdbRating?.takeIf { it > 0.0 }?.let { score ->
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            AsyncImage(
                                                model = remember(context) {
                                                    ImageRequest.Builder(context)
                                                        .data(R.raw.imdb_logo_2016)
                                                        .build()
                                                },
                                                contentDescription = "IMDb",
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier
                                                    .width(22.dp)
                                                    .height(12.dp)
                                            )
                                            Text(
                                                text = String.format(Locale.US, "%.1f", score),
                                                color = Color.White,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                    if (!isSeries) {
                                        letterboxdRating?.takeIf { it > 0.0 }?.let { score ->
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                AsyncImage(
                                                    model = remember(context) {
                                                        ImageRequest.Builder(context)
                                                            .data(R.raw.mdblist_letterboxd)
                                                            .build()
                                                    },
                                                    contentDescription = "Letterboxd",
                                                    contentScale = ContentScale.Fit,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Text(
                                                    text = String.format(Locale.US, "%.1f", score),
                                                    color = Color.White,
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    } else {
                                        rottenTomatoesRating?.takeIf { it > 0.0 }?.let { score ->
                                            val rtRes = when {
                                                score >= 75.0 -> R.raw.mdblist_tomatoes_certified
                                                score >= 60.0 -> R.raw.mdblist_tomatoes
                                                else -> R.raw.mdblist_tomatoes_rotten
                                            }
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                AsyncImage(
                                                    model = remember(context, rtRes) {
                                                        ImageRequest.Builder(context)
                                                            .data(rtRes)
                                                            .build()
                                                    },
                                                    contentDescription = "Rotten Tomatoes",
                                                    contentScale = ContentScale.Fit,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Text(
                                                    text = "${score.toInt()}%",
                                                    color = Color.White,
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Right: Floating frosted dark-glass action menu
                Column(
                    modifier = Modifier
                        .width(244.dp)
                        .clip(EchoCardShape)
                        .background(glassFill)
                        .border(1.dp, glassBorder, EchoCardShape)
                        .onPreviewKeyEvent { ev ->
                            val code = ev.nativeKeyEvent.keyCode
                            if (code == KeyEvent.KEYCODE_BACK && ev.type == KeyEventType.KeyUp) {
                                onDismiss()
                                true
                            } else if (!readyForInput && (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER)) {
                                true
                            } else {
                                false
                            }
                        }
                        .focusGroup()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = title,
                        color = Color.White.copy(alpha = 0.68f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                    val requesters = remember(contentKey, options.size) { List(options.size) { FocusRequester() } }
                    LaunchedEffect(contentKey, options.size) {
                        val target = requesters.getOrNull(initialIndex.coerceIn(0, (options.size - 1).coerceAtLeast(0)))
                            ?: return@LaunchedEffect
                        repeat(8) {
                            if (runCatching { target.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
                            delay(40)
                        }
                    }
                    options.forEachIndexed { i, option ->
                        EchoOptionPill(
                            option = option,
                            requester = requesters[i],
                            canTrigger = { readyForInput }
                        )
                    }
                }
            }
        }
    }
}

private fun echoOptionIconFor(label: String): ImageVector {
    val l = label.lowercase()
    return when {
        "detail" in l -> Icons.Outlined.Info
        "begin" in l || "start from" in l || "restart" in l -> Icons.Filled.Replay
        "play" in l || "resume" in l -> Icons.Filled.PlayArrow
        "watch" in l -> Icons.Outlined.Visibility
        "poster" in l || "thumb" in l || "backdrop" in l || "art" in l -> Icons.Outlined.Image
        "save" in l || "bin" in l || "library" in l || "list" in l -> Icons.Outlined.BookmarkBorder
        "remove" in l || "hide" in l || "delete" in l -> Icons.Filled.Close
        else -> Icons.Outlined.Info
    }
}

@Composable
private fun EchoOptionPill(
    option: EchoMenuOption,
    requester: FocusRequester,
    canTrigger: () -> Boolean
) {
    var focused by remember { mutableStateOf(false) }
    val fg = if (focused) Color(0xFF0A0C10) else Color.White.copy(alpha = 0.92f)
    val isDestructive = option.label.lowercase().let { "remove" in it || "delete" in it || "hide" in it }
    val focusFill = Color(0xFFEAF0F8)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(35.dp)
            .clip(EchoPillShape)
            .then(if (focused) Modifier.background(focusFill) else Modifier.background(Color.Transparent))
            .border(
                width = if (focused) 1.dp else 0.dp,
                color = if (focused) Color.White else Color.Transparent,
                shape = EchoPillShape
            )
            .focusRequester(requester)
            .onFocusChanged { focused = it.isFocused }
            .focusable(enabled = option.enabled)
            .clickable(
                enabled = option.enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { if (canTrigger()) option.onClick() }
            )
            .alpha(if (option.enabled) 1f else 0.42f)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = echoOptionIconFor(option.label),
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = option.label,
            color = fg,
            fontSize = 12.5.sp,
            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (!isDestructive) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = fg.copy(alpha = if (focused) 0.72f else 0.48f),
                modifier = Modifier.size(15.dp)
            )
        }
    }
}
