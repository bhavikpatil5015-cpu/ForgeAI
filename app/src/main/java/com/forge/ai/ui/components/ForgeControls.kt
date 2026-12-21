package com.forge.ai.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.forge.ai.ui.theme.forgeGlass
import com.forge.ai.ui.theme.ForgeBlue
import com.forge.ai.ui.theme.ForgeHairline
import com.forge.ai.ui.theme.ForgeSurface
import com.forge.ai.ui.theme.ForgeTextMuted
import com.forge.ai.ui.theme.ForgeTextPrimary
import com.forge.ai.ui.theme.ForgeTextSecondary

@Composable
fun ForgeCompactSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    androidx.compose.material3.Switch(checked = checked, onCheckedChange = onCheckedChange,
        modifier = modifier,
        colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = ForgeBlue))
}

@Composable
fun ForgeSlimSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier
) {
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(value, valueRange)
                setProgress { next -> onValueChange(next.coerceIn(valueRange)); true }
            }
            .pointerInput(valueRange) {
                detectTapGestures { offset ->
                    val nextFrac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                    onValueChange(valueRange.start + nextFrac * span)
                }
            }
            .pointerInput(valueRange) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val nextFrac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                    onValueChange(valueRange.start + nextFrac * span)
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val trackWidthPx = with(density) { maxWidth.toPx() }
        val thumbRadiusPx = with(density) { 8.dp.toPx() }
        val usablePx = (trackWidthPx - thumbRadiusPx * 2).coerceAtLeast(1f)
        val thumbOffsetDp = with(density) { (fraction * usablePx).toDp() }

        // Inactive track
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(CircleShape)
                .background(Color(0xFF262B36))
        )
        // Active track
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceAtLeast(0.01f))
                .height(4.dp)
                .clip(CircleShape)
                .background(ForgeBlue)
        )
        // Clean 16dp circular thumb
        Box(
            modifier = Modifier
                .offset(x = thumbOffsetDp)
                .size(16.dp)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}

@Composable
fun ForgeLabeledField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "",
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else 4,
    isPassword: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
            color = ForgeTextSecondary
        )
        Spacer(Modifier.height(6.dp))
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = ForgeSurface,
            border = BorderStroke(
                width = 1.dp,
                color = if (focused) ForgeBlue else ForgeHairline
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            androidx.compose.foundation.layout.Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) {
                        Text(
                            text = placeholder,
                            style = MaterialTheme.typography.bodyMedium,
                            color = ForgeTextMuted
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        singleLine = singleLine,
                        minLines = minLines,
                        maxLines = maxLines,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = ForgeTextPrimary),
                        cursorBrush = SolidColor(ForgeBlue),
                        visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { focused = it.isFocused }
                    )
                }
                if (trailing != null) {
                    Spacer(Modifier.width(8.dp))
                    trailing()
                }
            }
        }
    }
}

fun Modifier.forgePress(enabled:Boolean=true, action:()->Unit):Modifier = composed {
    val source=androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed=source.collectIsPressedAsState()
    val scale=androidx.compose.animation.core.animateFloatAsState(
        if(pressed.value) .97f else 1f,animationSpec=androidx.compose.animation.core.tween(100),label="Press")
    val feedback=androidx.compose.ui.platform.LocalHapticFeedback.current
    graphicsLayer { scaleX = scale.value; scaleY = scale.value }.clickable(source, null, enabled=enabled, role=androidx.compose.ui.semantics.Role.Button) {
        feedback.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
        action()
    }
}

internal fun moreLinesLabel(total:Int,expanded:Boolean):String? = when {
    total<=12 -> null
    expanded -> "Show fewer lines"
    else -> "Show all $total lines (${total-12} more)"
}

@Composable
internal fun LineToggle(total:Int,expanded:Boolean,onToggle:()->Unit) {
    moreLinesLabel(total,expanded)?.let { label ->
        androidx.compose.material3.TextButton(onClick=onToggle) {
            Text(label,style=androidx.compose.material3.MaterialTheme.typography.labelLarge,color=ForgeBlue)
        }
    }
}

@Composable
fun ForgeRoundAction(icon:androidx.compose.ui.graphics.vector.ImageVector, label:String,
    modifier:Modifier=Modifier, action:()->Unit) {
    Box(modifier.size(48.dp).forgePress(action=action),contentAlignment=Alignment.Center) {
        Box(Modifier.size(38.dp).forgeGlass(androidx.compose.foundation.shape.CircleShape),
            contentAlignment = Alignment.Center) {
            androidx.compose.material3.Icon(icon, label, Modifier.size(20.dp), tint = ForgeTextPrimary)
        }
    }
}

@Composable
fun ForgePopupSurface(modifier:Modifier=Modifier,content:@Composable ColumnScope.()->Unit) {
    val shape=androidx.compose.foundation.shape.RoundedCornerShape(24.dp)
    Surface(modifier=modifier.shadow(12.dp,shape,clip=false),
        shape=shape,color=ForgeSurface.copy(alpha=.96f),border=BorderStroke(.75.dp,ForgeHairline)) {
        Column(Modifier.animateContentSize(androidx.compose.animation.core.spring(
            dampingRatio=androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
            stiffness=androidx.compose.animation.core.Spring.StiffnessMediumLow)),content=content)
    }
}


@Composable
fun ForgeDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        containerColor = ForgeSurface.copy(alpha = .97f),
        tonalElevation = 0.dp,
        content = content
    )
}
