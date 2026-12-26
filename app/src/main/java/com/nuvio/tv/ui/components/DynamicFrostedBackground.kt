package com.nuvio.tv.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import coil3.BitmapImage
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

private val DefaultAmbientAccent = Color(0xFF1E2A3A)
private val DefaultAmbientSecondary = Color(0xFF141824)
private val BaseObsidian = Color(0xFF0A0C10)

private data class FrostedAccentPair(val primary: Color, val secondary: Color)

private val accentCache = object : LinkedHashMap<String, FrostedAccentPair>(64, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FrostedAccentPair>?) = size > 180
}

private fun extractFrostedAccentPair(bitmap: Bitmap): FrostedAccentPair? {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return null
    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

    // Ignore outer 12% border where rating pills, logos, or letterbox bars sit
    val xStart = (w * 0.12f).toInt().coerceIn(0, w - 1)
    val xEnd = (w * 0.88f).toInt().coerceIn(xStart + 1, w)
    val yStart = (h * 0.12f).toInt().coerceIn(0, h - 1)
    val yEnd = (h * 0.88f).toInt().coerceIn(yStart + 1, h)

    val bucketWeights = HashMap<Int, Float>()
    val bucketR = HashMap<Int, Float>()
    val bucketG = HashMap<Int, Float>()
    val bucketB = HashMap<Int, Float>()

    for (y in yStart until yEnd) {
        val rowOffset = y * w
        for (x in xStart until xEnd) {
            val p = pixels[rowOffset + x]
            if ((p ushr 24) < 128) continue
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val hi = max(r, max(g, b))
            val lo = min(r, min(g, b))
            // Skip near-black shadows and blown-out pure white text/highlights
            if (hi < 32 || (lo > 235 && hi - lo < 18)) continue
            val sat = if (hi == 0) 0f else (hi - lo) / hi.toFloat()
            val lum = hi / 255f
            // Balanced area + moderate saturation weight so the dominant poster mood wins
            // instead of small bright badges or accents.
            val weight = 1.0f + 0.85f * sat * (0.4f + 0.6f * lum)
            val key = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
            bucketWeights[key] = (bucketWeights[key] ?: 0f) + weight
            bucketR[key] = (bucketR[key] ?: 0f) + r * weight
            bucketG[key] = (bucketG[key] ?: 0f) + g * weight
            bucketB[key] = (bucketB[key] ?: 0f) + b * weight
        }
    }

    val sorted = bucketWeights.entries.sortedByDescending { it.value }
    var bestPrimaryWeight = 0f
    var bestPrimaryColor = DefaultAmbientAccent
    var bestSecondaryWeight = 0f
    var bestSecondaryColor = DefaultAmbientSecondary

    for ((key, weight) in sorted) {
        val r = ((bucketR[key] ?: 0f) / weight).toInt().coerceIn(0, 255)
        val g = ((bucketG[key] ?: 0f) / weight).toInt().coerceIn(0, 255)
        val b = ((bucketB[key] ?: 0f) / weight).toInt().coerceIn(0, 255)
        val candidate = Color(r, g, b)
        if (bestPrimaryWeight == 0f) {
            bestPrimaryWeight = weight
            bestPrimaryColor = candidate
        } else {
            val dr = candidate.red - bestPrimaryColor.red
            val dg = candidate.green - bestPrimaryColor.green
            val db = candidate.blue - bestPrimaryColor.blue
            if (dr * dr + dg * dg + db * db > 0.04f) {
                bestSecondaryWeight = weight
                bestSecondaryColor = candidate
                break
            }
        }
    }
    if (bestPrimaryWeight == 0f) return null
    if (bestSecondaryWeight == 0f) bestSecondaryColor = bestPrimaryColor
    return FrostedAccentPair(bestPrimaryColor, bestSecondaryColor)
}

@Composable
internal fun rememberDynamicFrostedColors(artworkUrl: String?): Pair<Color, Color> {
    val context = LocalContext.current
    var pair by remember {
        mutableStateOf(
            artworkUrl?.let { synchronized(accentCache) { accentCache[it] } }
                ?: FrostedAccentPair(DefaultAmbientAccent, DefaultAmbientSecondary)
        )
    }
    LaunchedEffect(artworkUrl) {
        val url = artworkUrl?.trim()?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        val cached = synchronized(accentCache) { accentCache[url] }
        if (cached != null) {
            pair = cached
            return@LaunchedEffect
        }
        val extracted = withContext(Dispatchers.IO) {
            runCatching {
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .allowHardware(false)
                    .size(48, 48)
                    .memoryCacheKey("dynamic_frosted_48:$url")
                    .build()
                val bmp = ((context.imageLoader.execute(request) as? SuccessResult)?.image as? BitmapImage)?.bitmap
                bmp?.let(::extractFrostedAccentPair)?.also { synchronized(accentCache) { accentCache[url] = it } }
            }.getOrElse {
                if (it is CancellationException) throw it
                null
            }
        }
        if (extracted != null) {
            pair = extracted
        }
    }
    val primary by animateColorAsState(targetValue = pair.primary, animationSpec = tween(520), label = "frostedPrimary")
    val secondary by animateColorAsState(targetValue = pair.secondary, animationSpec = tween(520), label = "frostedSecondary")
    return primary to secondary
}

/**
 * Dynamic frosted color ambient background matching Nuvio Echo's aesthetic, replacing flat grey
 * surfaces on Home, Library, and Discover at full vibrancy regardless of Color-Calm UI setting.
 */
@Composable
fun DynamicFrostedBackdrop(
    artworkUrl: String?,
    modifier: Modifier = Modifier
) {
    val (primary, secondary) = rememberDynamicFrostedColors(artworkUrl)

    Box(modifier = modifier.fillMaxSize().background(BaseObsidian)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primary.copy(alpha = 0.42f),
                        primary.copy(alpha = 0.18f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.24f, h * 0.20f),
                    radius = max(w, h) * 0.88f
                )
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        secondary.copy(alpha = 0.34f),
                        secondary.copy(alpha = 0.14f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.82f, h * 0.78f),
                    radius = max(w, h) * 0.84f
                )
            )
            drawRect(
                brush = Brush.verticalGradient(
                    0f to Color(0x1E0A0C10),
                    0.5f to Color(0x320A0C10),
                    1f to Color(0x5E080A0E)
                )
            )
        }
    }
}
