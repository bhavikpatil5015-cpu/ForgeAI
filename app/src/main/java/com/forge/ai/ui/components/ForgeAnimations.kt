package com.forge.ai.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.outlined.AutoAwesome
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.forge.ai.ui.theme.ForgeBlue
import com.forge.ai.ui.theme.ForgeMotion

@Composable
fun ForgeSpark(
    accentColor: Color = ForgeBlue,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val reducedMotion = remember { ForgeMotion.isReducedMotion(context) }
    val pulse=if(reducedMotion) null else rememberInfiniteTransition(label="Forge activity").animateFloat(
        initialValue=.72f,targetValue=1f,
        animationSpec=infiniteRepeatable(tween(850,easing=FastOutSlowInEasing),RepeatMode.Reverse),
        label="Spark")
    androidx.compose.material3.Icon(
        androidx.compose.material.icons.Icons.Outlined.AutoAwesome,null,tint=accentColor,
        modifier=modifier.graphicsLayer {
            val phase=pulse?.value ?: 1f
            alpha=phase
            scaleX=.7f+.3f*phase
            scaleY=scaleX
            rotationZ=(phase-1f)*20f
        })
}

@Composable
fun LiveVoiceWaveform(
    color: Color = ForgeBlue,
    modifier: Modifier = Modifier
) {
    val context=LocalContext.current
    if(remember(context) { ForgeMotion.isReducedMotion(context) }) {
        androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Outlined.AutoAwesome,"Listening",modifier.size(20.dp),tint=color)
        return
    }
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
    color: Color = ForgeBlue,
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
