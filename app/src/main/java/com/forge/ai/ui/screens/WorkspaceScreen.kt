package com.forge.ai.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.forge.ai.domain.model.ForgeTask
import com.forge.ai.domain.model.WorkspaceFileItem
import com.forge.ai.ui.theme.AgentCyan
import com.forge.ai.ui.theme.ForgeBackground
import com.forge.ai.ui.theme.ForgeBorder
import com.forge.ai.ui.theme.ForgeError
import com.forge.ai.ui.theme.ForgeSurface
import com.forge.ai.ui.theme.ForgeTextPrimary
import com.forge.ai.ui.theme.ForgeTextSecondary
import com.forge.ai.ui.theme.NvidiaGreen
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceScreen(
    files: List<WorkspaceFileItem>,
    tasks: List<ForgeTask>,
    onBack: () -> Unit,
    onReadFile: suspend (String) -> String,
    onDeleteFile: (String) -> Unit,
    onAddTask: (String, String) -> Unit,
    onToggleTask: (String) -> Unit,
    onDeleteTask: (String) -> Unit,
    onClearCompletedTasks: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var viewingFileTitle by remember { mutableStateOf<String?>(null) }
    var viewingFileContent by remember { mutableStateOf("") }
    var newTaskTitle by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = ForgeSurface),
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            title = { Text("Forge Workspace & Tasks") }
        )

        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = ForgeSurface,
            contentColor = AgentCyan
        ) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("Files (${files.size})") }
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("Tasks (${tasks.count { !it.isCompleted }})") }
            )
        }

        if (selectedTab == 0) {
            if (files.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("No workspace files yet.", color = ForgeTextPrimary)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Ask Forge Agent to create code, notes, or JSON files.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ForgeTextSecondary
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(files, key = { it.name }) { item ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        viewingFileContent = onReadFile(item.name)
                                        viewingFileTitle = item.name
                                    }
                                },
                            shape = RoundedCornerShape(12.dp),
                            color = ForgeSurface,
                            border = BorderStroke(1.dp, ForgeBorder)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Description, contentDescription = null, tint = AgentCyan)
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.name, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "${item.sizeBytes} bytes",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ForgeTextSecondary
                                    )
                                }
                                IconButton(onClick = { onDeleteFile(item.name) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete", tint = ForgeError)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = newTaskTitle,
                        onValueChange = { newTaskTitle = it },
                        placeholder = { Text("Add a task...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    FilledIconButton(
                        onClick = {
                            if (newTaskTitle.isNotBlank()) {
                                onAddTask(newTaskTitle, "")
                                newTaskTitle = ""
                            }
                        },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = NvidiaGreen,
                            contentColor = ForgeBackground
                        )
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add Task")
                    }
                }

                if (tasks.any { it.isCompleted }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = onClearCompletedTasks) {
                            Text("Clear Completed", color = ForgeTextSecondary)
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(tasks, key = { it.id }) { task ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = ForgeSurface,
                            border = BorderStroke(1.dp, ForgeBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = task.isCompleted,
                                    onCheckedChange = { onToggleTask(task.id) },
                                    colors = CheckboxDefaults.colors(checkedColor = NvidiaGreen)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = task.title,
                                        style = MaterialTheme.typography.bodyLarge.copy(
                                            textDecoration = if (task.isCompleted) TextDecoration.LineThrough else TextDecoration.None
                                        ),
                                        color = if (task.isCompleted) ForgeTextSecondary else ForgeTextPrimary
                                    )
                                    if (task.details.isNotBlank()) {
                                        Text(
                                            text = task.details,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = ForgeTextSecondary
                                        )
                                    }
                                }
                                IconButton(onClick = { onDeleteTask(task.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete", tint = ForgeTextSecondary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (viewingFileTitle != null) {
        AlertDialog(
            onDismissRequest = { viewingFileTitle = null },
            title = { Text(viewingFileTitle ?: "") },
            text = {
                Text(
                    text = viewingFileContent,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                )
            },
            dismissButton = {
                TextButton(onClick = {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, viewingFileTitle)
                        putExtra(Intent.EXTRA_TEXT, viewingFileContent)
                    }
                    context.startActivity(Intent.createChooser(intent, "Share ${viewingFileTitle}"))
                }) {
                    Text("Share")
                }
            },
            confirmButton = {
                TextButton(onClick = { viewingFileTitle = null }) {
                    Text("Close")
                }
            }
        )
    }
}
