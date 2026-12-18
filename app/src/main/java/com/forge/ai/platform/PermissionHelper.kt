package com.forge.ai.platform

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.forge.ai.ui.theme.ElectricAmber
import com.forge.ai.ui.theme.ForgeBackground
import com.forge.ai.ui.theme.ForgeHairline
import com.forge.ai.ui.theme.ForgeSurface
import com.forge.ai.ui.theme.ForgeTextPrimary
import com.forge.ai.ui.theme.ForgeTextSecondary

enum class ForgePermissionType(
    val permissions: Array<String>,
    val title: String,
    val rationale: String
) {
    MICROPHONE(
        permissions = arrayOf(Manifest.permission.RECORD_AUDIO),
        title = "Microphone Access",
        rationale = "Forge AI uses your microphone only when you tap Voice Input so you can speak naturally."
    ),
    CAMERA(
        permissions = arrayOf(Manifest.permission.CAMERA),
        title = "Camera Access",
        rationale = "Camera access lets you snap a photo and attach it directly to your conversation."
    ),
    LOCATION(
        permissions = arrayOf(
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION
        ),
        title = "Location Access",
        rationale = "Location helps Forge AI find nearby places, accurate routes, and travel times."
    ),
    NOTIFICATIONS(
        permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.POST_NOTIFICATIONS)
        } else emptyArray(),
        title = "Notification Access",
        rationale = "Allow notifications so Forge AI can alert you when background agent tasks finish."
    )
}

data class PermissionRationaleState(
    val type: ForgePermissionType,
    val isPermanentlyDenied: Boolean
)

object PermissionHelper {

    fun isGranted(context: Context, type: ForgePermissionType): Boolean {
        if (type.permissions.isEmpty()) return true
        return type.permissions.any { perm ->
            ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun shouldShowRationale(activity: Activity?, type: ForgePermissionType): Boolean {
        if (activity == null || type.permissions.isEmpty()) return false
        return type.permissions.any { perm ->
            ActivityCompat.shouldShowRequestPermissionRationale(activity, perm)
        }
    }

    fun openAppSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionRationaleSheet(
    state: PermissionRationaleState,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit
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
                .padding(horizontal = 22.dp, vertical = 12.dp)
        ) {
            Text(
                text = state.type.title,
                style = MaterialTheme.typography.titleLarge,
                color = ForgeTextPrimary
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (state.isPermanentlyDenied) {
                    "${state.type.rationale} Please enable it in Android App Settings."
                } else {
                    state.type.rationale
                },
                style = MaterialTheme.typography.bodyMedium,
                color = ForgeTextSecondary
            )
            Spacer(Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    border = BorderStroke(0.5.dp, ForgeHairline),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Not now", color = ForgeTextSecondary)
                }
                Button(
                    onClick = {
                        if (state.isPermanentlyDenied) onOpenSettings() else onRetry()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricAmber,
                        contentColor = ForgeBackground
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (state.isPermanentlyDenied) "Open App Settings" else "Retry")
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
