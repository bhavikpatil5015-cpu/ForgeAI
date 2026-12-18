package com.forge.ai.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.forge.ai.ui.theme.ElectricAmber
import com.forge.ai.ui.theme.ForgeMotion

@Composable
fun ForgeAmberSpark(
    accentColor: Color = ElectricAmber,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val reducedMotion = remember { ForgeMotion.isReducedMotion(context) }
    val pulse: Float
    val glowAlpha: Float

    if (reducedMotion) {
        pulse = 1.0f
        glowAlpha = 0.28f
    } else {
        val transition = rememberInfiniteTransition(label = "amber_spark")
        val animPulse by transition.animateFloat(
            initialValue = 1.00f,
            targetValue = 1.04f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "spark_pulse"
        )
        val animGlow by transition.animateFloat(
            initialValue = 0.22f,
            targetValue = 0.38f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "spark_glow"
        )
        pulse = animPulse
        glowAlpha = animGlow
    }

    Box(
        modifier = modifier.size(72.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(72.dp).scale(pulse)) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = glowAlpha),
                        accentColor.copy(alpha = 0.05f),
                        Color.Transparent
                    )
                )
            )
            val w = size.width
            val h = size.height
            fun sx(v: Float) = w * (v / 108f)
            fun sy(v: Float) = h * (v / 108f)

            val flamePath = Path().apply {
                fillType = PathFillType.EvenOdd
                moveTo(sx(54f), sy(18f))
                cubicTo(sx(64f), sy(35f), sx(84f), sy(48f), sx(84f), sy(67f))
                cubicTo(sx(84f), sy(84f), sx(70f), sy(95f), sx(54f), sy(95f))
                cubicTo(sx(38f), sy(95f), sx(24f), sy(84f), sx(24f), sy(67f))
                cubicTo(sx(24f), sy(48f), sx(44f), sy(35f), sx(54f), sy(18f))
                close()

                // Inner negative-space spark
                moveTo(sx(54f), sy(46f))
                quadraticTo(sx(58f), sy(61f), sx(70f), sy(65f))
                quadraticTo(sx(58f), sy(69f), sx(54f), sy(84f))
                quadraticTo(sx(50f), sy(69f), sx(38f), sy(65f))
                quadraticTo(sx(50f), sy(61f), sx(54f), sy(46f))
                close()
            }
            drawPath(
                path = flamePath,
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFFFFC078), accentColor, Color(0xFFD95300)),
                    start = Offset(sx(30f), sy(20f)),
                    end = Offset(sx(78f), sy(92f))
                )
            )

            val accentSpark = Path().apply {
                moveTo(sx(77f), sy(20f))
                quadraticTo(sx(79f), sy(25.5f), sx(84f), sy(27.5f))
                quadraticTo(sx(79f), sy(29.5f), sx(77f), sy(35f))
                quadraticTo(sx(75f), sy(29.5f), sx(70f), sy(27.5f))
                quadraticTo(sx(75f), sy(25.5f), sx(77f), sy(20f))
                close()
            }
            drawPath(
                path = accentSpark,
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFFFFD8A8), accentColor),
                    start = Offset(sx(70f), sy(20f)),
                    end = Offset(sx(84f), sy(35f))
                )
            )
        }
    }
}

@Composable
fun LiveVoiceWaveform(
    color: Color = ElectricAmber,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "voice_wave")
    val bars = listOf(0, 120, 240, 120).mapIndexed { i, delay ->
        transition.animateFloat(
            initialValue = 6f,
            targetValue = 18f,
            animationSpec = infiniteRepeatable(
                animation = tween(380, delayMillis = delay, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "bar_$i"
        )
    }

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        bars.forEach { h ->
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(h.value.dp)
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}

@Composable
fun StreamingTypingDots(
    color: Color = ElectricAmber,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "typing_dots")
    val phase1 by transition.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(550, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot1"
    )
    val phase2 by transition.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(550, delayMillis = 160, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot2"
    )
    val phase3 by transition.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(550, delayMillis = 320, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot3"
    )

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        listOf(phase1, phase2, phase3).forEach { alpha ->
            Canvas(modifier = Modifier.size(6.dp).scale(0.75f + 0.35f * alpha)) {
                drawCircle(color = color.copy(alpha = alpha))
            }
        }
    }
}
