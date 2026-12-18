package com.forge.ai.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.forge.ai.domain.model.ForgeSkill
import com.forge.ai.domain.model.SkillCategory
import com.forge.ai.ui.components.ForgeCompactSwitch
import com.forge.ai.ui.components.ForgeLabeledField
import com.forge.ai.ui.theme.ElectricAmber
import com.forge.ai.ui.theme.ForgeBackground
import com.forge.ai.ui.theme.ForgeHairline
import com.forge.ai.ui.theme.ForgeSurface
import com.forge.ai.ui.theme.ForgeTextMuted
import com.forge.ai.ui.theme.ForgeTextPrimary
import com.forge.ai.ui.theme.ForgeTextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkillsScreen(
    skills: List<ForgeSkill>,
    onBack: () -> Unit,
    onToggleSkill: (String) -> Unit,
    onAddCustomSkill: (
        name: String,
        roleBadge: String,
        category: SkillCategory,
        description: String,
        instructions: String
    ) -> Unit,
    onDeleteCustomSkill: (String) -> Unit
) {
    var selectedCategory by remember { mutableStateOf<SkillCategory?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current

    val filtered = remember(skills, selectedCategory) {
        if (selectedCategory == null) skills else skills.filter { it.category == selectedCategory }
    }
    val activeCount = skills.count { it.isEnabled }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = ForgeBackground,
                titleContentColor = ForgeTextPrimary
            ),
            navigationIcon = {
                IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            title = {
                Column {
                    Text("Skills", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "$activeCount active · injected into Assistant & Agent",
                        style = MaterialTheme.typography.labelMedium,
                        color = ForgeTextSecondary
                    )
                }
            },
            actions = {
                IconButton(
                    onClick = { showCreateDialog = true },
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = "New Skill", tint = ElectricAmber)
                }
            }
        )

        // Category Filter Pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SkillFilterPill(
                label = "All",
                selected = selectedCategory == null,
                onClick = { selectedCategory = null }
            )
            SkillCategory.entries.forEach { cat ->
                SkillFilterPill(
                    label = cat.label,
                    selected = selectedCategory == cat,
                    onClick = { selectedCategory = cat }
                )
            }
            Spacer(Modifier.width(12.dp))
        }

        HorizontalDivider(thickness = 0.5.dp, color = ForgeHairline)

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 20.dp,
                end = 20.dp,
                bottom = 24.dp
            )
        ) {
            itemsIndexed(filtered, key = { _, s -> s.id }) { index, skill ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 15.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = skill.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = ForgeTextPrimary
                            )
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (skill.isEnabled) ElectricAmber.copy(alpha = 0.14f) else ForgeSurface,
                                border = BorderStroke(0.5.dp, if (skill.isEnabled) ElectricAmber else ForgeHairline)
                            ) {
                                Text(
                                    text = skill.roleBadge.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (skill.isEnabled) ElectricAmber else ForgeTextSecondary,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = skill.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = ForgeTextSecondary
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (skill.isCustom) {
                            IconButton(
                                onClick = { onDeleteCustomSkill(skill.id) },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    Icons.Default.DeleteOutline,
                                    contentDescription = "Delete custom skill",
                                    tint = ForgeTextMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(Modifier.width(4.dp))
                        }
                        ForgeCompactSwitch(
                            checked = skill.isEnabled,
                            onCheckedChange = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleSkill(skill.id)
                            }
                        )
                    }
                }
                if (index < filtered.lastIndex) {
                    HorizontalDivider(thickness = 0.5.dp, color = ForgeHairline)
                }
            }
        }
    }

    if (showCreateDialog) {
        var name by remember { mutableStateOf("") }
        var role by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        var instructions by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = ForgeSurface,
            title = { Text("Create Custom Skill", color = ForgeTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ForgeLabeledField(
                        label = "Skill Name",
                        value = name,
                        onValueChange = { name = it },
                        placeholder = "e.g., Pitch Critic"
                    )
                    ForgeLabeledField(
                        label = "Role Badge",
                        value = role,
                        onValueChange = { role = it },
                        placeholder = "e.g., Strategist"
                    )
                    ForgeLabeledField(
                        label = "Short Description",
                        value = desc,
                        onValueChange = { desc = it },
                        placeholder = "What this skill does"
                    )
                    ForgeLabeledField(
                        label = "Instructions",
                        value = instructions,
                        onValueChange = { instructions = it },
                        placeholder = "Exact behavior injected into AI prompt...",
                        singleLine = false,
                        minLines = 3,
                        maxLines = 5
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("Cancel", color = ForgeTextSecondary)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (name.isNotBlank() && instructions.isNotBlank()) {
                            onAddCustomSkill(name, role, SkillCategory.EXPERT, desc, instructions)
                            showCreateDialog = false
                        }
                    }
                ) {
                    Text("Save Skill", color = ElectricAmber)
                }
            }
        )
    }
}

@Composable
private fun SkillFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (selected) ElectricAmber.copy(alpha = 0.14f) else ForgeSurface,
        border = BorderStroke(1.dp, if (selected) ElectricAmber else ForgeHairline),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = if (selected) ElectricAmber else ForgeTextPrimary,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}
