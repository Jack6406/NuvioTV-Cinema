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
import androidx.compose.runtime.collectAsState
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
import com.nuvio.tv.core.player.JioStbPreferences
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

    var bestPrimaryWeight = 0f
    var bestPrimaryColor = DefaultAmbientAccent
    var bestSecondaryWeight = 0f
    var bestSecondaryColor = DefaultAmbientSecondary

    val bucketWeights = HashMap<Int, Float>()
    val bucketR = HashMap<Int, Float>()
    val bucketG = HashMap<Int, Float>()
    val bucketB = HashMap<Int, Float>()

    for (p in pixels) {
        if ((p ushr 24) < 128) continue
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        val hi = max(r, max(g, b))
        val lo = min(r, min(g, b))
        if (hi < 28) continue
        val sat = if (hi == 0) 0f else (hi - lo) / hi.toFloat()
        val lum = hi / 255f
        val weight = 0.6f + 2.2f * sat * lum
        val key = ((r shr 5) shl 6) or ((g shr 5) shl 3) or (b shr 5)
        bucketWeights[key] = (bucketWeights[key] ?: 0f) + weight
        bucketR[key] = (bucketR[key] ?: 0f) + r * weight
        bucketG[key] = (bucketG[key] ?: 0f) + g * weight
        bucketB[key] = (bucketB[key] ?: 0f) + b * weight
    }

    val sorted = bucketWeights.entries.sortedByDescending { it.value }
    for ((key, weight) in sorted) {
        val r = ((bucketR[key] ?: 0f) / weight).toInt().coerceIn(0, 255)
        val g = ((bucketG[key] ?: 0f) / weight).toInt().coerceIn(0, 255)
        val b = ((bucketB[key] ?: 0f) / weight).toInt().coerceIn(0, 255)
        val candidate = Color(r, g, b)
        if (bestPrimaryWeight == 0f) {
            bestPrimaryWeight = weight
            bestPrimaryColor = candidate
        } else {
            val dr = (candidate.red - bestPrimaryColor.red)
            val dg = (candidate.green - bestPrimaryColor.green)
            val db = (candidate.blue - bestPrimaryColor.blue)
            if (dr * dr + dg * dg + db * db > 0.05f) {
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
                    .size(24, 24)
                    .memoryCacheKey("dynamic_frosted_24:$url")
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
    val primary by animateColorAsState(targetValue = pair.primary, animationSpec = tween(550), label = "frostedPrimary")
    val secondary by animateColorAsState(targetValue = pair.secondary, animationSpec = tween(550), label = "frostedSecondary")
    return primary to secondary
}

/**
 * Dynamic frosted color ambient background matching Nuvio Echo's aesthetic, replacing flat grey
 * surfaces on Home, Library, and Discover while staying lightweight for 2 GB RAM TV boxes.
 */
@Composable
fun DynamicFrostedBackdrop(
    artworkUrl: String?,
    modifier: Modifier = Modifier
) {
    val (primary, secondary) = rememberDynamicFrostedColors(artworkUrl)
    val calmMode by JioStbPreferences.projectorColorCalmEnabled.collectAsState()
    val alphaScale = if (calmMode) 0.68f else 1.0f

    Box(modifier = modifier.fillMaxSize().background(BaseObsidian)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primary.copy(alpha = 0.34f * alphaScale),
                        primary.copy(alpha = 0.14f * alphaScale),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.22f, h * 0.18f),
                    radius = max(w, h) * 0.85f
                )
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        secondary.copy(alpha = 0.28f * alphaScale),
                        secondary.copy(alpha = 0.10f * alphaScale),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.82f, h * 0.78f),
                    radius = max(w, h) * 0.80f
                )
            )
            // Subtle frosted depth veil so cards & text remain crisp on projectors
            drawRect(
                brush = Brush.verticalGradient(
                    0f to Color(0x240A0C10),
                    0.5f to Color(0x380A0C10),
                    1f to Color(0x66080A0E)
                )
            )
        }
    }
}
