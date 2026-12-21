package com.forge.ai.ui.components

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.forge.ai.platform.AttachmentItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun AttachmentSheet(
    expanded:Boolean,
    onDismiss:()->Unit,
    onTakePhoto:()->Unit,
    onPickMedia:()->Unit,
    onPickDocuments:()->Unit,
    onPickFiles:()->Unit
) {
    ForgeDropdownMenu(expanded,onDismiss) {
        listOf(Triple("Camera",Icons.Outlined.CameraAlt,onTakePhoto),
            Triple("Images",Icons.Outlined.PhotoLibrary,onPickMedia),
            Triple("Text documents",Icons.Outlined.Description,onPickDocuments),
            Triple("Import files",Icons.Outlined.FolderOpen,onPickFiles)).forEach { (name,icon,select) ->
            DropdownMenuItem({Text(name)}, {onDismiss();select()},modifier=Modifier.heightIn(min=48.dp),leadingIcon={Icon(icon,null,tint=MaterialTheme.colorScheme.primary)})
        }
    }
}

@Composable
fun AttachmentPreview(item:AttachmentItem) {
    val thumb by produceState<android.graphics.Bitmap?>(null,item.id) {
        val data=item.imageDataUri ?: return@produceState
        value = attachmentThumbnail(data, 256)
    }
    val bitmap=thumb
    if(bitmap!=null) Image(bitmap.asImageBitmap(),item.name,Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)),
        contentScale=ContentScale.Crop)
    else Icon(Icons.Outlined.Description,null,Modifier.size(22.dp),tint=MaterialTheme.colorScheme.primary)
}

internal suspend fun attachmentThumbnail(data: String, maxSide: Int): android.graphics.Bitmap? =
    withContext(Dispatchers.Default) {
        runCatching {
            val bytes=Base64.decode(data.substringAfter(','),Base64.DEFAULT)
            val options=BitmapFactory.Options().apply { inJustDecodeBounds=true }
            BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
            options.inJustDecodeBounds=false
            while(maxOf(options.outWidth,options.outHeight)/options.inSampleSize.coerceAtLeast(1)>maxSide)
                options.inSampleSize=options.inSampleSize.coerceAtLeast(1)*2
            BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
        }.getOrNull()
    }
