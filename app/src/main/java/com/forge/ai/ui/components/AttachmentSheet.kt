package com.forge.ai.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.forge.ai.ui.theme.ElectricAmber
import com.forge.ai.ui.theme.ForgeHairline
import com.forge.ai.ui.theme.ForgeSurface
import com.forge.ai.ui.theme.ForgeTextPrimary
import com.forge.ai.ui.theme.ForgeTextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttachmentSheet(
    onDismiss: () -> Unit,
    onTakePhoto: () -> Unit,
    onPickMedia: () -> Unit,
    onPickDocuments: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ForgeSurface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp, vertical = 10.dp)
        ) {
            Text(
                text = "Attach to Forge AI",
                style = MaterialTheme.typography.titleLarge,
                color = ForgeTextPrimary,
                modifier = Modifier.padding(bottom = 12.dp)
            )

            AttachmentOptionRow(
                icon = Icons.Default.CameraAlt,
                title = "Camera",
                subtitle = "Take a photo right now",
                onClick = {
                    onDismiss()
                    onTakePhoto()
                }
            )
            HorizontalDivider(thickness = 0.5.dp, color = ForgeHairline)
            AttachmentOptionRow(
                icon = Icons.Default.PhotoLibrary,
                title = "Photos & Videos",
                subtitle = "Pick from gallery (no broad storage access)",
                onClick = {
                    onDismiss()
                    onPickMedia()
                }
            )
            HorizontalDivider(thickness = 0.5.dp, color = ForgeHairline)
            AttachmentOptionRow(
                icon = Icons.Default.Description,
                title = "Files & Documents",
                subtitle = "PDF, TXT, MD, CSV, JSON, code files",
                onClick = {
                    onDismiss()
                    onPickDocuments()
                }
            )
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun AttachmentOptionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = ElectricAmber,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = ForgeTextPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = ForgeTextSecondary)
        }
    }
}
