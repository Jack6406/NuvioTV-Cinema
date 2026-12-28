package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text

/**
 * Full-screen calibration utility for the XGIMI Elfin Flip projector:
 * - Page 0: Focus & Keystone Geometry Grid (edge-to-edge crosshairs, 5% overscan, corner circles)
 * - Page 1: HDR Black-Level & White Clipping Bars (PLUGE near-black + stepped near-white ramp)
 * Use Left/Right on the D-pad to switch patterns and Back to exit.
 */
@Composable
fun ProjectorCalibrationScreen(
    onBackPress: () -> Unit
) {
    var activePattern by remember { mutableIntStateOf(0) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    when (event.key) {
                        Key.DirectionLeft, Key.DirectionRight, Key.Enter, Key.DirectionCenter -> {
                            activePattern = if (activePattern == 0) 1 else 0
                            true
                        }
                        Key.Back, Key.Escape -> {
                            onBackPress()
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
    ) {
        if (activePattern == 0) {
            FocusKeystoneGrid()
        } else {
            BlackWhiteClippingPattern()
        }

        // Subtle remote hint pill at bottom center
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 24.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color.Black.copy(alpha = 0.72f))
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (activePattern == 0) "Focus & Keystone Grid" else "Black-Level & White Clipping",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "◄ ► Switch Pattern  ·  Back Exit",
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun FocusKeystoneGrid() {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val cols = 16
        val rows = 9

        // Fine grid lines
        for (i in 0..cols) {
            val x = w * i / cols
            drawLine(
                color = if (i == cols / 2) Color.White else Color.White.copy(alpha = 0.35f),
                start = Offset(x, 0f),
                end = Offset(x, h),
                strokeWidth = if (i == cols / 2) 2.5f else 1f
            )
        }
        for (j in 0..rows) {
            val y = h * j / rows
            drawLine(
                color = if (j == rows / 2) Color.White else Color.White.copy(alpha = 0.35f),
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = if (j == rows / 2) 2.5f else 1f
            )
        }

        // Edge-to-edge border + 5% overscan frame
        drawRect(color = Color.White, style = Stroke(width = 3f))
        val ox = w * 0.05f
        val oy = h * 0.05f
        drawRect(
            color = Color(0xFF38BDF8),
            topLeft = Offset(ox, oy),
            size = Size(w - ox * 2f, h - oy * 2f),
            style = Stroke(width = 2f)
        )

        // Center focus circle & target cross
        val center = Offset(w / 2f, h / 2f)
        val radius = minOf(w, h) * 0.22f
        drawCircle(color = Color.White, radius = radius, center = center, style = Stroke(width = 2.5f))
        drawCircle(color = Color(0xFFFBBF24), radius = radius * 0.45f, center = center, style = Stroke(width = 2f))

        // Corner sharpness rings
        val cr = minOf(w, h) * 0.07f
        val pad = cr + 20f
        listOf(
            Offset(pad, pad),
            Offset(w - pad, pad),
            Offset(pad, h - pad),
            Offset(w - pad, h - pad)
        ).forEach { c ->
            drawCircle(color = Color.White, radius = cr, center = c, style = Stroke(width = 2f))
            drawCircle(color = Color.White.copy(alpha = 0.6f), radius = cr * 0.45f, center = c, style = Stroke(width = 1.5f))
        }
    }
}

@Composable
private fun BlackWhiteClippingPattern() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0A0A))
            .padding(horizontal = 48.dp, vertical = 56.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Near-Black Ramp (PLUGE) — adjust brightness until 0 & 4 merge, 8+ stay distinct",
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val blackLevels = listOf(0, 4, 8, 12, 16, 20, 24, 32, 40)
                blackLevels.forEach { v ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .background(Color(v, v, v)),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Text(
                            text = v.toString(),
                            color = Color.White.copy(alpha = 0.45f),
                            fontSize = 11.sp,
                            modifier = Modifier.padding(bottom = 10.dp)
                        )
                    }
                }
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Near-White Ramp — adjust contrast until 235–251 stay separated without clipping",
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val whiteLevels = listOf(210, 220, 228, 235, 239, 243, 247, 251, 255)
                whiteLevels.forEach { v ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .background(Color(v, v, v)),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Text(
                            text = v.toString(),
                            color = Color.Black.copy(alpha = 0.55f),
                            fontSize = 11.sp,
                            modifier = Modifier.padding(bottom = 10.dp)
                        )
                    }
                }
            }
        }
    }
}
