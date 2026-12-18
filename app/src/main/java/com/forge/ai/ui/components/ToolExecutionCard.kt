package com.forge.ai.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.forge.ai.domain.model.ToolExecutionLog
import com.forge.ai.domain.model.ToolStatus
import com.forge.ai.ui.theme.AgentCyan
import com.forge.ai.ui.theme.ForgeBackground
import com.forge.ai.ui.theme.ForgeBorder
import com.forge.ai.ui.theme.ForgeError
import com.forge.ai.ui.theme.ForgeTextPrimary
import com.forge.ai.ui.theme.ForgeTextSecondary
import com.forge.ai.ui.theme.NvidiaGreen

@Composable
fun ToolExecutionCard(
    log: ToolExecutionLog,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded },
        shape = RoundedCornerShape(10.dp),
        color = ForgeBackground,
        border = BorderStroke(
            width = 1.dp,
            color = when (log.status) {
                ToolStatus.RUNNING -> AgentCyan
                ToolStatus.ERROR -> ForgeError
                ToolStatus.SUCCESS -> ForgeBorder
            }
        )
    ) {
        Column(
            modifier = Modifier
                .padding(10.dp)
                .animateContentSize(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    when (log.status) {
                        ToolStatus.RUNNING -> CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = AgentCyan
                        )
                        ToolStatus.SUCCESS -> Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Success",
                            tint = NvidiaGreen,
                            modifier = Modifier.size(16.dp)
                        )
                        ToolStatus.ERROR -> Icon(
                            imageVector = Icons.Default.Error,
                            contentDescription = "Error",
                            tint = ForgeError,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Default.Build,
                        contentDescription = null,
                        tint = AgentCyan,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = log.toolName,
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                        color = ForgeTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (log.durationMs > 0) {
                        Text(
                            text = "${log.durationMs}ms",
                            style = MaterialTheme.typography.labelMedium,
                            color = ForgeTextSecondary
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = "Toggle details",
                        tint = ForgeTextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    Text(
                        text = "Args: ${log.argumentsJson}",
                        style = MaterialTheme.typography.bodySmall,
                        color = ForgeTextSecondary
                    )
                    if (log.output.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = log.output.take(1500),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (log.status == ToolStatus.ERROR) ForgeError else ForgeTextPrimary
                        )
                    }
                }
            }
        }
    }
}
