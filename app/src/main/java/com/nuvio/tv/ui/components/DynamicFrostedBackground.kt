package com.nuvio.tv.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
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
import kotlin.math.roundToInt

private val DefaultAmbientAccent = Color(0xFF1E2A3A)
private val DefaultAmbientSecondary = Color(0xFF141824)

// Nuvio Echo AmbientPageWash constants
private const val WASH_READ_WIDTH = 64
private const val WASH_READ_HEIGHT = 36
private const val WASH_BLUR_PASSES = 3
private const val WASH_BLUR_RADIUS = 5
private const val WASH_KEEP_WIDTH = 192
private const val WASH_KEEP_HEIGHT = 108
private const val WASH_MEAN_VALUE = 0.34f
private const val WASH_MAX_LIFT = 2.6f
private const val WASH_TOP_LIGHT = 0.92f
private const val WASH_BOTTOM_LIGHT = 0.48f
private const val WASH_SATURATION = 1.15f
private val WASH_MIDNIGHT_SLATE = Color(0xFF090B0F)
private const val WASH_CROSSFADE_MS = 1_200

private data class FrostedAccentPair(val primary: Color, val secondary: Color)

private val accentCache = object : LinkedHashMap<String, FrostedAccentPair>(64, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FrostedAccentPair>?) = size > 180
}

private val washCache = object : LinkedHashMap<String, ImageBitmap>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 12
}

private fun extractFrostedAccentPair(bitmap: Bitmap): FrostedAccentPair? {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return null
    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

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
            val px = pixels[rowOffset + x]
            val a = (px ushr 24) and 0xFF
            if (a < 180) continue
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF

            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            val lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
            if (lum < 0.08f || lum > 0.94f) continue
            val sat = if (maxC == 0) 0f else (maxC - minC).toFloat() / maxC.toFloat()

            val bucket = ((r shr 5) shl 6) or ((g shr 5) shl 3) or (b shr 5)
            val weight = 0.25f + (sat * sat * 2.5f) + (if (lum in 0.22f..0.72f) 0.5f else 0.1f)
            bucketWeights[bucket] = (bucketWeights[bucket] ?: 0f) + weight
            bucketR[bucket] = (bucketR[bucket] ?: 0f) + r * weight
            bucketG[bucket] = (bucketG[bucket] ?: 0f) + g * weight
            bucketB[bucket] = (bucketB[bucket] ?: 0f) + b * weight
        }
    }

    if (bucketWeights.isEmpty()) return null
    val ranked = bucketWeights.entries.sortedByDescending { it.value }

    fun colorForBucket(bucket: Int, targetMinLum: Float, targetMaxLum: Float): Color {
        val wSum = bucketWeights[bucket] ?: 1f
        val r = ((bucketR[bucket] ?: 0f) / wSum).coerceIn(0f, 255f) / 255f
        val g = ((bucketG[bucket] ?: 0f) / wSum).coerceIn(0f, 255f) / 255f
        val b = ((bucketB[bucket] ?: 0f) / wSum).coerceIn(0f, 255f) / 255f
        val lum = 0.299f * r + 0.587f * g + 0.114f * b
        val scale = when {
            lum < targetMinLum && lum > 0.01f -> targetMinLum / lum
            lum > targetMaxLum -> targetMaxLum / lum
            else -> 1f
        }
        return Color(
            red = (r * scale).coerceIn(0f, 1f),
            green = (g * scale).coerceIn(0f, 1f),
            blue = (b * scale).coerceIn(0f, 1f),
            alpha = 1f
        )
    }

    val bestPrimaryColor = colorForBucket(ranked[0].key, 0.24f, 0.55f)
    val bestSecondaryColor = if (ranked.size > 1) {
        colorForBucket(ranked[1].key, 0.16f, 0.42f)
    } else {
        bestPrimaryColor.copy(
            red = bestPrimaryColor.red * 0.72f,
            green = bestPrimaryColor.green * 0.72f,
            blue = bestPrimaryColor.blue * 0.72f
        )
    }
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
        val url = artworkUrl?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        val cached = synchronized(accentCache) { accentCache[url] }
        if (cached != null) {
            pair = cached
            return@LaunchedEffect
        }
        val extracted = try {
            withContext(Dispatchers.IO) {
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .allowHardware(false)
                    .size(48, 48)
                    .memoryCacheKey("dynamic_frosted_48:$url")
                    .build()
                val bmp = ((context.imageLoader.execute(request) as? SuccessResult)?.image as? BitmapImage)?.bitmap
                bmp?.let(::extractFrostedAccentPair)?.also { synchronized(accentCache) { accentCache[url] = it } }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
        if (extracted != null) pair = extracted
    }

    val primary by animateColorAsState(targetValue = pair.primary, animationSpec = tween(520), label = "frostedPrimary")
    val secondary by animateColorAsState(targetValue = pair.secondary, animationSpec = tween(520), label = "frostedSecondary")
    return primary to secondary
}

/**
 * Port of Nuvio Echo's AmbientPageWash: decodes the focused artwork at 64x36, applies a 3-pass
 * Gaussian box blur, normalizes brightness/saturation with a top-to-bottom vignette, upscales to
 * 192x108, and crossfades smoothly over 1.2s behind Home, Discover, and Library.
 */
@Composable
fun DynamicFrostedBackdrop(
    artworkUrl: String?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var shown by remember { mutableStateOf<ImageBitmap?>(artworkUrl?.let { synchronized(washCache) { washCache[it] } }) }
    var previous by remember { mutableStateOf<ImageBitmap?>(null) }
    val fade = remember { Animatable(1f) }

    LaunchedEffect(artworkUrl) {
        val url = artworkUrl?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        val next = synchronized(washCache) { washCache[url] } ?: try {
            withContext(Dispatchers.IO) {
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .allowHardware(false)
                    .size(WASH_READ_WIDTH, WASH_READ_HEIGHT)
                    .memoryCacheKey("ambient_wash_64x36:$url")
                    .build()
                val bitmap = ((context.imageLoader.execute(request) as? SuccessResult)?.image as? BitmapImage)?.bitmap
                bitmap?.let(::washOf)?.also { synchronized(washCache) { washCache[url] = it } }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        } ?: return@LaunchedEffect
        if (next === shown) return@LaunchedEffect
        previous = shown
        shown = next
        fade.snapTo(0f)
        fade.animateTo(1f, tween(WASH_CROSSFADE_MS))
        previous = null
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(WASH_MIDNIGHT_SLATE)
                val dst = IntSize(size.width.roundToInt(), size.height.roundToInt())
                val alpha = fade.value
                previous?.takeIf { alpha < 1f }?.let {
                    drawImage(
                        image = it,
                        srcOffset = IntOffset.Zero,
                        srcSize = IntSize(it.width, it.height),
                        dstOffset = IntOffset.Zero,
                        dstSize = dst,
                        filterQuality = FilterQuality.Low
                    )
                }
                shown?.let {
                    drawImage(
                        image = it,
                        srcOffset = IntOffset.Zero,
                        srcSize = IntSize(it.width, it.height),
                        dstOffset = IntOffset.Zero,
                        dstSize = dst,
                        alpha = alpha,
                        filterQuality = FilterQuality.Low
                    )
                }
            }
    )
}

private fun washOf(source: Bitmap): ImageBitmap? {
    if (source.width <= 0 || source.height <= 0) return null
    val small = if (source.width == WASH_READ_WIDTH && source.height == WASH_READ_HEIGHT) source
    else Bitmap.createScaledBitmap(source, WASH_READ_WIDTH, WASH_READ_HEIGHT, true)
    val w = small.width
    val h = small.height
    val pixels = IntArray(w * h)
    small.getPixels(pixels, 0, w, 0, 0, w, h)
    val r = FloatArray(w * h) { ((pixels[it] shr 16) and 0xFF).toFloat() }
    val g = FloatArray(w * h) { ((pixels[it] shr 8) and 0xFF).toFloat() }
    val b = FloatArray(w * h) { (pixels[it] and 0xFF).toFloat() }
    repeat(WASH_BLUR_PASSES) {
        for (channel in arrayOf(r, g, b)) {
            boxBlur(channel, w, h, WASH_BLUR_RADIUS, horizontal = true)
            boxBlur(channel, w, h, WASH_BLUR_RADIUS, horizontal = false)
        }
    }
    val hsv = FloatArray(3)
    var valueSum = 0f
    for (i in 0 until w * h) {
        android.graphics.Color.RGBToHSV(r[i].toInt(), g[i].toInt(), b[i].toInt(), hsv)
        valueSum += hsv[2]
    }
    val gain = (WASH_MEAN_VALUE / (valueSum / (w * h)).coerceAtLeast(0.01f)).coerceAtMost(WASH_MAX_LIFT)
    for (y in 0 until h) {
        val light = WASH_TOP_LIGHT + (WASH_BOTTOM_LIGHT - WASH_TOP_LIGHT) * (y / (h - 1f).coerceAtLeast(1f))
        for (x in 0 until w) {
            val i = y * w + x
            android.graphics.Color.RGBToHSV(r[i].toInt(), g[i].toInt(), b[i].toInt(), hsv)
            hsv[1] = (hsv[1] * WASH_SATURATION).coerceAtMost(0.9f)
            hsv[2] = (hsv[2] * gain).coerceAtMost(0.75f) * light
            pixels[i] = android.graphics.Color.HSVToColor(hsv)
        }
    }
    val blurred = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    return Bitmap.createScaledBitmap(blurred, WASH_KEEP_WIDTH, WASH_KEEP_HEIGHT, true).asImageBitmap()
}

private fun boxBlur(channel: FloatArray, w: Int, h: Int, radius: Int, horizontal: Boolean) {
    val lines = if (horizontal) h else w
    val length = if (horizontal) w else h
    val line = FloatArray(length)
    val span = radius * 2 + 1
    for (l in 0 until lines) {
        fun at(k: Int) = if (horizontal) l * w + k else k * w + l
        for (k in 0 until length) line[k] = channel[at(k)]
        var sum = 0f
        for (k in -radius..radius) sum += line[k.coerceIn(0, length - 1)]
        for (k in 0 until length) {
            channel[at(k)] = sum / span
            sum += line[(k + radius + 1).coerceAtMost(length - 1)] - line[(k - radius).coerceAtLeast(0)]
        }
    }
}
