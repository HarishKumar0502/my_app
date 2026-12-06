package com.mylife.ai.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Friday's HUD palette: deep navy, holographic cyan, amber accents. */
object Hud {
    val Background = Color(0xFF04070C)
    val Panel = Color(0xFF0A1420)
    val PanelEdge = Color(0xFF1B3A4F)
    val Cyan = Color(0xFF29E6FF)
    val CyanDim = Color(0xFF167C8F)
    val Amber = Color(0xFFFFB547)
    val Text = Color(0xFFD5F3FF)
    val TextDim = Color(0xFF6E8DA0)
    val Danger = Color(0xFFFF5370)
    val Ok = Color(0xFF4DFFB0)

    val mono = FontFamily.Monospace
    val label = TextStyle(fontFamily = mono, fontSize = 11.sp, letterSpacing = 2.sp, color = TextDim)
    val title = TextStyle(fontFamily = mono, fontSize = 22.sp, letterSpacing = 6.sp, fontWeight = FontWeight.Bold, color = Cyan)
}

@Composable
fun FridayTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Hud.Cyan,
            onPrimary = Hud.Background,
            primaryContainer = Hud.CyanDim,
            onPrimaryContainer = Hud.Text,
            secondary = Hud.Amber,
            onSecondary = Hud.Background,
            background = Hud.Background,
            onBackground = Hud.Text,
            surface = Hud.Background,
            onSurface = Hud.Text,
            surfaceVariant = Hud.Panel,
            onSurfaceVariant = Hud.Text,
            surfaceContainer = Hud.Panel,
            outline = Hud.PanelEdge,
            error = Hud.Danger,
        ),
        content = content,
    )
}

enum class OrbState { IDLE, LISTENING, THINKING, SPEAKING }

/**
 * The animated core: rotating segmented rings around a glowing center that swells with the voice level.
 * Pure Canvas drawing, an original design.
 */
@Composable
fun ArcReactor(state: OrbState, level: Float, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "orb")
    val speed = when (state) {
        OrbState.IDLE -> 14000
        OrbState.LISTENING -> 5000
        OrbState.THINKING -> 1600
        OrbState.SPEAKING -> 7000
    }
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(speed, easing = LinearEasing)), label = "spin")
    val breathe by t.animateFloat(0.85f, 1f, infiniteRepeatable(tween(1800), RepeatMode.Reverse), label = "breathe")
    val voice by animateFloatAsState(level.coerceIn(0f, 1f), tween(90), label = "voice")
    val accent = if (state == OrbState.THINKING) Hud.Amber else Hud.Cyan

    Canvas(modifier) {
        val r = min(size.width, size.height) / 2f
        val c = center
        val pulse = when (state) {
            OrbState.LISTENING -> 0.75f + voice * 0.45f
            OrbState.SPEAKING -> breathe * 1.05f
            else -> breathe * 0.9f
        }

        // Soft glow behind everything
        drawCircle(
            Brush.radialGradient(listOf(accent.copy(alpha = 0.28f * pulse), Color.Transparent), c, r * 1.05f),
            r * 1.05f, c
        )

        // Outer tick ring
        rotate(spin * 0.25f, c) {
            for (i in 0 until 72) {
                val a = Math.toRadians(i * 5.0)
                val long = i % 6 == 0
                val inner = r * (if (long) 0.86f else 0.90f)
                drawLine(
                    accent.copy(alpha = if (long) 0.8f else 0.35f),
                    Offset(c.x + inner * cos(a).toFloat(), c.y + inner * sin(a).toFloat()),
                    Offset(c.x + r * 0.95f * cos(a).toFloat(), c.y + r * 0.95f * sin(a).toFloat()),
                    strokeWidth = if (long) 3f else 1.5f,
                )
            }
        }

        // Segmented ring, counter-rotating
        rotate(-spin, c) { segments(c, r * 0.76f, 6, 38f, accent.copy(alpha = 0.9f), r * 0.045f) }
        // Thin full ring
        drawCircle(accent.copy(alpha = 0.35f), r * 0.68f, c, style = Stroke(1.5f))
        // Inner amber arcs
        rotate(spin * 1.6f, c) { segments(c, r * 0.6f, 3, 70f, Hud.Amber.copy(alpha = 0.85f), r * 0.02f) }
        // Inner ring
        rotate(-spin * 0.8f, c) { segments(c, r * 0.5f, 12, 18f, accent.copy(alpha = 0.6f), r * 0.03f) }

        // Core
        val core = r * 0.30f * pulse
        drawCircle(
            Brush.radialGradient(
                listOf(Color.White, accent, accent.copy(alpha = 0.25f), Color.Transparent), c, core * 1.6f
            ),
            core * 1.6f, c
        )
        drawCircle(Color.White.copy(alpha = 0.9f), core * 0.35f, c)
    }
}

private fun DrawScope.segments(c: Offset, radius: Float, count: Int, sweep: Float, color: Color, width: Float) {
    val step = 360f / count
    for (i in 0 until count) {
        drawArc(
            color, i * step, sweep, useCenter = false,
            topLeft = Offset(c.x - radius, c.y - radius), size = Size(radius * 2, radius * 2),
            style = Stroke(width, cap = StrokeCap.Butt),
        )
    }
}

/** A HUD panel with cut corners and a thin glowing edge. */
@Composable
fun HudPanel(modifier: Modifier = Modifier, title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = CutCornerShape(topStart = 14.dp, bottomEnd = 14.dp)
    Box(
        modifier
            .fillMaxWidth()
            .background(Hud.Panel.copy(alpha = 0.85f), shape)
            .border(1.dp, Brush.linearGradient(listOf(Hud.Cyan.copy(alpha = 0.7f), Hud.PanelEdge)), shape)
            .padding(14.dp)
    ) {
        Column {
            if (title != null) Text(title.uppercase(), style = Hud.label.copy(color = Hud.Cyan), modifier = Modifier.padding(bottom = 8.dp))
            content()
        }
    }
}

/** Maps Android's mic level (about -2..10 dB) to 0..1 for the orb. */
fun rmsToLevel(rmsDb: Float): Float = ((rmsDb + 2f) / 12f).coerceIn(0f, 1f)
