package com.forge.ai.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

@Composable
fun Modifier.forgeBackdrop(): Modifier {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    return background(Brush.linearGradient(
        0f to if (dark) Color(0xFF394858) else Color(0xFFE1ECFC),
        .34f to colors.background,
        .68f to colors.background,
        1f to if (dark) Color(0xFF273544) else Color(0xFFDCE8FA)
    ))
}

@Composable
fun Modifier.forgeGlass(shape: Shape): Modifier {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    return clip(shape).background(Brush.verticalGradient(
        0f to if (dark) Color(0xFF465364) else Color(0xFFFDFEFF),
        .36f to colors.surfaceVariant,
        1f to colors.surface
    )).border(
        .75.dp,
        Brush.verticalGradient(listOf(
            if (dark) Color(0xFFA2B1C3) else Color(0xFFB9CBE1),
            colors.outlineVariant,
            colors.outlineVariant.copy(alpha = .7f)
        )),
        shape
    )
}

@Composable
fun ForgeStar(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val radius = size.minDimension / 2
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0x8867BDFF), Color(0x2945A0FF), Color.Transparent),
                center = center,
                radius = radius
            ),
            radius = radius
        )
        val tips = listOf(Offset(0f, -.78f), Offset(.78f, 0f), Offset(0f, .78f), Offset(-.78f, 0f))
        val folds = listOf(Offset(.22f, -.22f), Offset(.22f, .22f), Offset(-.22f, .22f), Offset(-.22f, -.22f))
        fun facet(a: Offset, b: Offset, color: Color) {
            drawPath(Path().apply {
                moveTo(center.x, center.y)
                lineTo(center.x + a.x * radius, center.y + a.y * radius)
                lineTo(center.x + b.x * radius, center.y + b.y * radius)
                close()
            }, color)
        }
        tips.indices.forEach { i ->
            facet(tips[i], folds[i], Color(0xFF5AABFF))
            facet(folds[i], tips[(i + 1) % tips.size], Color(0xFFD0F2FF))
        }
    }
}


@Composable
fun ForgeHorizon(modifier: Modifier = Modifier) {
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    val tint = if (dark) Color(0xFF8FBDF5) else Color(0xFF78A8E7)
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val ribbon = Path().apply {
            moveTo(0f, h * .84f)
            cubicTo(w * .22f, h * .78f, w * .27f, h * .35f, w * .51f, h * .35f)
            cubicTo(w * .72f, h * .35f, w * .75f, h * .52f, w, h * .12f)
            lineTo(w, h * .49f)
            cubicTo(w * .77f, h * .73f, w * .65f, h * .38f, w * .50f, h * .39f)
            cubicTo(w * .32f, h * .40f, w * .20f, h * .90f, 0f, h * .94f)
            close()
        }
        drawPath(ribbon, Brush.radialGradient(
            listOf(tint.copy(alpha = .58f), tint.copy(alpha = .14f), Color.Transparent),
            center = Offset(w * .5f, h * .36f),
            radius = w * .66f
        ))
    }
}
