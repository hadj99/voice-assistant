package com.example.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.parser.AliasCategory
import com.example.parser.AliasRule

@Composable
fun AliasesScreen(
    aliases: List<AliasRule>,
    onSaveAlias: (AliasRule) -> Unit,
    onDeleteAlias: (Long) -> Unit
) {
    var editingAlias by remember { mutableStateOf<AliasRule?>(null) }
    var showDialog by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 700.dp)
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { Spacer(Modifier.height(6.dp)) }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Synonyms & Aliases", style = MaterialTheme.typography.headlineMedium)
                        Text(
                            "Map short spoken phrases to apps, contacts, or canonical commands.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = {
                            editingAlias = null
                            showDialog = true
                        },
                        modifier = Modifier.testTag("add_alias_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Text("Add")
                    }
                }
            }

            items(aliases, key = { it.id }) { alias ->
                com.example.ui.components.GlassCockpitCard(cornerRadius = 16.dp) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = alias.category.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "\"${alias.phrase}\"  →  \"${alias.replacement}\"",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        IconButton(onClick = {
                            editingAlias = alias
                            showDialog = true
                        }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Edit alias ${alias.phrase}")
                        }
                        IconButton(onClick = { onDeleteAlias(alias.id) }) {
                            Icon(
                                Icons.Rounded.Delete,
                                contentDescription = "Delete alias ${alias.phrase}",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(20.dp)) }
        }
    }

    if (showDialog) {
        AliasEditDialog(
            initial = editingAlias,
            onDismiss = { showDialog = false },
            onSave = { rule ->
                onSaveAlias(rule)
                showDialog = false
            }
        )
    }
}

@Composable
private fun AliasEditDialog(
    initial: AliasRule?,
    onDismiss: () -> Unit,
    onSave: (AliasRule) -> Unit
) {
    var phrase by remember { mutableStateOf(initial?.phrase.orEmpty()) }
    var replacement by remember { mutableStateOf(initial?.replacement.orEmpty()) }
    var category by remember { mutableStateOf(initial?.category ?: AliasCategory.COMMAND) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New Alias Rule" else "Edit Alias Rule") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AliasCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat.name) }
                        )
                    }
                }
                OutlinedTextField(
                    value = phrase,
                    onValueChange = { phrase = it },
                    label = { Text("Spoken phrase (e.g. yt, skip)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("alias_phrase_input")
                )
                OutlinedTextField(
                    value = replacement,
                    onValueChange = { replacement = it },
                    label = { Text("Maps to (e.g. YouTube, next)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("alias_replacement_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (phrase.isNotBlank() && replacement.isNotBlank()) {
                        onSave(
                            AliasRule(
                                id = initial?.id ?: 0L,
                                phrase = phrase.trim(),
                                replacement = replacement.trim(),
                                category = category,
                                isBuiltIn = initial?.isBuiltIn ?: false
                            )
                        )
                    }
                },
                modifier = Modifier.testTag("alias_save_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
