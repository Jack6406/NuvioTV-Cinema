package com.nuvio.tv.ui.components

import com.nuvio.tv.ui.theme.NuvioTheme

import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.ImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.allowRgb565
import coil3.request.crossfade
import coil3.size.Precision
import com.nuvio.tv.core.network.imageNetworkFetcherFactory
import com.nuvio.tv.domain.model.StreamBadge
import okio.Path.Companion.toOkioPath
import kotlin.math.round

/**
 * Shared badge ImageRequest cache. Badges with the same URL and target decode
 * dimensions share a single [ImageRequest] instance across all composables in
 * the stream list. This avoids per-item allocations of builder objects and
 * intermediate strings that pressure the GC on low-memory TV devices.
 *
 * The cache is keyed by the Coil memory-cache key (url + dimensions) and is
 * bounded by the number of unique badge images (typically 10-30 in practice).
 * Entries are never evicted — they live for the process lifetime which is fine
 * because they hold no bitmaps, only request metadata.
 */
private val badgeImageRequestCache = HashMap<String, ImageRequest>(32)

private var badgeImageLoader: ImageLoader? = null

private fun getBadgeImageLoader(context: android.content.Context): ImageLoader {
    badgeImageLoader?.let { return it }
    val loader = ImageLoader.Builder(context.applicationContext)
        .components {
            add(imageNetworkFetcherFactory())
        }
        .memoryCache {
            MemoryCache.Builder()
                .maxSizePercent(context.applicationContext, 0.05)
                .build()
        }
        .diskCache {
            DiskCache.Builder()
                .directory(context.applicationContext.cacheDir.resolve("badge_cache").toOkioPath())
                .maxSizeBytes(com.nuvio.tv.core.DiskCacheBudget.BADGES)
                .build()
        }
        .precision(Precision.INEXACT)
        .crossfade(false)
        .allowHardware(true)
        .allowRgb565(true)
        .build()
    badgeImageLoader = loader
    return loader
}

/** Shared shape instance — all badge chips use the same corner radius. */
private val BadgeChipShape = RoundedCornerShape(6.dp)

/** Marquee scroll speed — matches FocusMarqueeText velocity for visual consistency. */
private val MarqueeVelocity = 45.dp

@Composable
fun StreamBadgeChips(
    badges: List<StreamBadge>,
    fileSizeBytes: Long? = null,
    showFileSizeBadge: Boolean = false,
    animate: Boolean = false,
    focused: Boolean = false,
    modifier: Modifier = Modifier
) {
    val imageBadges = remember(badges) { badges.filter { it.imageURL.isNotBlank() } }
    val labelBadges = remember(badges) {
        badges.filter { it.imageURL.isBlank() && it.name.isNotBlank() && it.tagStyle == StreamBadge.STYLE_LABEL }
    }
    val sizeBytes = fileSizeBytes.takeIf { showFileSizeBadge }
    if (imageBadges.isEmpty() && labelBadges.isEmpty() && sizeBytes == null) return

    val chipAlpha = if (animate) {
        val alpha = remember { androidx.compose.animation.core.Animatable(0f) }
        androidx.compose.runtime.LaunchedEffect(Unit) {
            alpha.animateTo(1f, animationSpec = androidx.compose.animation.core.tween(200))
        }
        alpha.value
    } else {
        1f
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds()
            .then(if (focused) Modifier.basicMarquee(iterations = Int.MAX_VALUE, velocity = MarqueeVelocity, spacing = MarqueeSpacing(36.dp)) else Modifier)
            .then(if (chipAlpha < 1f) Modifier.alpha(chipAlpha) else Modifier),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            modifier = Modifier.wrapContentWidth(align = Alignment.Start, unbounded = true),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)
        ) {
            labelBadges.forEach { badge ->
                StreamLabelBadgeChip(badge = badge)
            }
            imageBadges.forEach { badge ->
                StreamImportedBadgeChip(badge = badge)
            }
            if (sizeBytes != null) {
                StreamFileSizeBadge(bytes = sizeBytes)
            }
        }
    }
}

@Composable
private fun StreamFileSizeBadge(bytes: Long) {
    val gbTemplate = stringResource(R.string.unit_size_gb)
    val mbTemplate = stringResource(R.string.unit_size_mb)
    val label = remember(bytes, gbTemplate, mbTemplate) {
        val gib = bytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
        if (gib >= 1.0) {
            val roundedGiB = round(gib * 10.0) / 10.0
            gbTemplate.format(roundedGiB.toString())
        } else {
            val mib = bytes.toDouble() / (1024.0 * 1024.0)
            mbTemplate.format(round(mib).toInt().toString())
        }
    }
    Box(
        modifier = Modifier
            .height(20.dp)
            .clip(BadgeChipShape)
            .background(Color(0xFF0A0C0C), BadgeChipShape)
            .border(NuvioTheme.spacing.hairline, Color(0xFF0A0C0C), BadgeChipShape)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = stringResource(R.string.streams_size, label),
            style = MaterialTheme.typography.labelSmall,
            color = Color.White
        )
    }
}

/** A source's own badge: its name on its colour, shaped as the file size badge. */
@Composable
private fun StreamLabelBadgeChip(badge: StreamBadge, monochrome: Boolean = false) {
    val background = remember(badge.tagColor, monochrome) {
        if (monochrome) Color(0x28FFFFFF) else (badge.tagColor.toBadgeColorOrNull() ?: Color(0xFF0A0C0C))
    }
    val text = remember(badge.textColor, monochrome) {
        if (monochrome) Color.White.copy(alpha = 0.94f) else (badge.textColor.toBadgeColorOrNull() ?: Color.White)
    }
    val border = remember(badge.borderColor, monochrome) {
        if (monochrome) Color(0x52FFFFFF) else (badge.borderColor.toBadgeColorOrNull() ?: background)
    }
    val label = com.nuvio.tv.core.usenet.BuiltInUsenetService.badgeText(badge.name)?.let { (id, episode) ->
        if (episode != null) stringResource(id, episode) else stringResource(id)
    } ?: badge.name
    Box(
        modifier = Modifier
            .height(20.dp)
            .clip(BadgeChipShape)
            .background(background, BadgeChipShape)
            .border(NuvioTheme.spacing.hairline, border, BadgeChipShape)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = text
        )
    }
}

@Composable
internal fun StreamImportedBadgeChip(
    badge: StreamBadge,
    crossfade: Boolean = false,
    monochrome: Boolean = false
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val backgroundColor = remember(badge.tagColor, badge.tagStyle, monochrome) {
        if (monochrome) {
            Color(0x24FFFFFF)
        } else {
            badge.tagColor.toBadgeColorOrNull()
                ?.takeIf { badge.tagStyle.equals("filled", ignoreCase = true) }
        }
    }
    val outlineColor = remember(badge.borderColor, monochrome) {
        if (monochrome) Color(0x4DFFFFFF) else badge.borderColor.toBadgeColorOrNull()
    }
    val monochromeFilter = remember(monochrome) {
        if (monochrome) {
            ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
        } else {
            null
        }
    }
    // Pre-upscale: decode at 2× target pixels so the hardware compositor
    // has enough pixel data for smooth edges inside Card RenderNodes.
    val decodeHeight = remember(density) {
        with(density) { NuvioTheme.spacing.lg.roundToPx() } * 2
    }
    // Use a wide max-width to let Coil decode at aspect ratio constrained by height.
    val decodeWidth = remember(density) {
        with(density) { 92.dp.roundToPx() } * 2
    }
    // Reuse ImageRequest instances across composables via a shared HashMap.
    // This avoids creating a new Builder + intermediate strings per badge per
    // recomposition and ensures Coil's internal equality checks hit the same
    // object reference — preventing redundant decode dispatches.
    val cacheKey = "${badge.imageURL}_${decodeWidth}x${decodeHeight}"
    val imageRequest = remember(cacheKey) {
        badgeImageRequestCache.getOrPut(cacheKey) {
            ImageRequest.Builder(context)
                .data(badge.imageURL)
                .size(width = decodeWidth, height = decodeHeight)
                .memoryCacheKey(cacheKey)
                .diskCacheKey(badge.imageURL)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .diskCachePolicy(CachePolicy.ENABLED)
                .crossfade(false)
                .build()
        }
    }
    val chipModifier = Modifier
        .height(20.dp)
        .then(if (monochrome) Modifier.clip(BadgeChipShape) else Modifier)
        .then(if (backgroundColor != null) Modifier.background(backgroundColor, BadgeChipShape) else Modifier)
        .then(if (outlineColor != null) Modifier.border(NuvioTheme.spacing.hairline, outlineColor, BadgeChipShape) else Modifier)

    Box(
        modifier = chipModifier
            .padding(horizontal = if (monochrome) 6.dp else 3.dp, vertical = NuvioTheme.spacing.xxs),
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = imageRequest,
            imageLoader = getBadgeImageLoader(context),
            contentDescription = badge.name,
            colorFilter = monochromeFilter,
            modifier = Modifier
                .height(NuvioTheme.spacing.lg)
                .widthIn(min = 34.dp, max = 92.dp)
                .clip(BadgeChipShape),
            contentScale = ContentScale.Fit
        )
    }
}

private fun String.toBadgeColorOrNull(): Color? {
    val hex = trim().removePrefix("#")
    val argb = when (hex.length) {
        6 -> "FF$hex"
        8 -> hex
        else -> return null
    }
    return argb.toLongOrNull(16)?.let { Color(it) }
}


/**
 * Monochrome frosted-glass stream badge row used on the Cinema Detail Hero and Loading Overlay.
 * Renders the user's configured custom StreamBadge items in monochrome, falling back to sleek
 * monochrome text capsules when no custom badge rules matched.
 */
@Composable
fun MonochromeStreamBadgesRow(
    badges: List<StreamBadge>,
    fallbackLabels: List<String> = emptyList(),
    centered: Boolean = false,
    showUncachedTorBox: Boolean = false,
    modifier: Modifier = Modifier
) {
    val imageBadges = remember(badges) { badges.filter { it.imageURL.isNotBlank() } }
    val labelBadges = remember(badges) {
        badges.filter { it.imageURL.isBlank() && it.name.isNotBlank() && it.tagStyle == StreamBadge.STYLE_LABEL }
    }
    val hasCustomBadges = imageBadges.isNotEmpty() || labelBadges.isNotEmpty()
    if (!hasCustomBadges && fallbackLabels.isEmpty() && !showUncachedTorBox) return

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(
            space = 6.dp,
            alignment = if (centered) Alignment.CenterHorizontally else Alignment.Start
        ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (hasCustomBadges) {
            labelBadges.forEach { badge ->
                StreamLabelBadgeChip(badge = badge, monochrome = false)
            }
            imageBadges.forEach { badge ->
                StreamImportedBadgeChip(badge = badge, monochrome = false)
            }
        } else {
            fallbackLabels.forEach { label ->
                Box(
                    modifier = Modifier
                        .height(20.dp)
                        .clip(BadgeChipShape)
                        .background(Color(0x28FFFFFF), BadgeChipShape)
                        .border(0.75.dp, Color(0x52FFFFFF), BadgeChipShape)
                        .padding(horizontal = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.94f),
                        maxLines = 1
                    )
                }
            }
        }
        if (showUncachedTorBox) {
            UncachedTorBoxBadge()
        }
    }
}

@Composable
fun UncachedTorBoxBadge(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .height(20.dp)
            .clip(BadgeChipShape)
            .background(Color(0x38F59E0B), BadgeChipShape)
            .border(0.75.dp, Color(0x99FBBF24), BadgeChipShape)
            .padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "Uncached · TorBox",
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFFFDE68A),
            maxLines = 1
        )
    }
}


@Composable
fun CachedStreamBadge(
    label: String = "Cached",
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(20.dp)
            .clip(BadgeChipShape)
            .background(Color(0x2E10B981), BadgeChipShape)
            .border(0.75.dp, Color(0x9934D399), BadgeChipShape)
            .padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFFA7F3D0),
            maxLines = 1
        )
    }
}
