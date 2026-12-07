package com.irminsul.codex.presentation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.irminsul.codex.domain.knowledge.KnowledgeEntity
import com.irminsul.codex.domain.knowledge.KnowledgeEntityType
import com.irminsul.codex.domain.knowledge.KnowledgeRelationshipType
import com.irminsul.codex.presentation.viewmodel.KnowledgeViewModel

@Composable
fun KnowledgeScreen(
    viewModel: KnowledgeViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var name by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var entityTypeName by rememberSaveable { mutableStateOf(KnowledgeEntityType.OTHER.name) }
    var entityTypeExpanded by rememberSaveable { mutableStateOf(false) }
    var targetEntityId by rememberSaveable { mutableStateOf("") }
    var targetMenuExpanded by rememberSaveable { mutableStateOf(false) }
    var relationshipTypeName by rememberSaveable { mutableStateOf(KnowledgeRelationshipType.RELATED_TO.name) }
    var relationshipMenuExpanded by rememberSaveable { mutableStateOf(false) }
    val entityType = KnowledgeEntityType.valueOf(entityTypeName)
    val relationshipType = KnowledgeRelationshipType.valueOf(relationshipTypeName)

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            horizontal = IrminsulSpacing.lg,
            vertical = IrminsulSpacing.md
        ),
        verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                Text("Knowledge", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "Build a connected reference of people, concepts, projects, decisions, and events. Search covers the latest 200 entities stored on this device.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(IrminsulSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)
                ) {
                    Text("Add an entity", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Name") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Description (optional)") },
                        minLines = 2,
                        maxLines = 4
                    )
                    TextButton(onClick = { entityTypeExpanded = true }) {
                        Text("Type: " + entityType.name.lowercase().replace('_', ' '))
                    }
                    DropdownMenu(
                        expanded = entityTypeExpanded,
                        onDismissRequest = { entityTypeExpanded = false }
                    ) {
                        KnowledgeEntityType.entries.forEach { type ->
                            DropdownMenuItem(
                                text = { Text(type.name.lowercase().replace('_', ' ')) },
                                onClick = { entityTypeName = type.name; entityTypeExpanded = false }
                            )
                        }
                    }
                    Button(
                        onClick = {
                            viewModel.createEntity(name, description, entityType)
                            name = ""
                            description = ""
                        },
                        enabled = name.isNotBlank() && !state.isSaving
                    ) { Text(if (state.isSaving) "Saving…" else "Save entity") }
                }
            }
        }
        item {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = viewModel::search,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Search knowledge") },
                singleLine = true
            )
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    if (state.searchQuery.isBlank()) "Recent entities" else "Matching entities",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                TextButton(onClick = viewModel::refresh, enabled = !state.isLoading) { Text("Refresh") }
            }
        }
        state.error?.let { error -> item { Text(error, color = MaterialTheme.colorScheme.error) } }
        state.message?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.primary) } }
        when {
            state.isLoading && state.entities.isEmpty() -> item { Text("Loading encrypted knowledge…") }
            state.visibleEntities.isEmpty() -> item {
                Text(
                    if (state.searchQuery.isBlank()) "No knowledge entities yet. Add a person, concept, project, or decision above."
                    else "No entities match this search in the recent local window.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            else -> items(state.visibleEntities, key = { it.id }) { entity ->
                KnowledgeEntityCard(entity) { viewModel.selectEntity(entity.id) }
            }
        }

        state.selectedEntity?.let { selected ->
            item {
                KnowledgeEntityDetail(
                    entity = selected,
                    relationships = state.selectedRelationships,
                    entities = state.entities,
                    targetEntityId = targetEntityId,
                    onTargetEntityChange = { targetEntityId = it },
                    targetMenuExpanded = targetMenuExpanded,
                    onTargetMenuExpandedChange = { targetMenuExpanded = it },
                    relationshipTypeName = relationshipTypeName,
                    relationshipMenuExpanded = relationshipMenuExpanded,
                    onRelationshipTypeChange = { relationshipTypeName = it },
                    onRelationshipMenuExpandedChange = { relationshipMenuExpanded = it },
                    isSaving = state.isSaving,
                    onCreateRelationship = { viewModel.createRelationship(targetEntityId, relationshipType) },
                    onClose = {
                        viewModel.closeEntity()
                        targetEntityId = ""
                    }
                )
            }
        }
    }
}

@Composable
private fun KnowledgeEntityCard(entity: KnowledgeEntity, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(IrminsulSpacing.md),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(entity.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                entity.type.name.lowercase().replace('_', ' '),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            entity.description?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
            }
        }
    }
}

@Composable
private fun KnowledgeEntityDetail(
    entity: KnowledgeEntity,
    relationships: List<com.irminsul.codex.domain.knowledge.KnowledgeRelationship>,
    entities: List<KnowledgeEntity>,
    targetEntityId: String,
    onTargetEntityChange: (String) -> Unit,
    targetMenuExpanded: Boolean,
    onTargetMenuExpandedChange: (Boolean) -> Unit,
    relationshipTypeName: String,
    relationshipMenuExpanded: Boolean,
    onRelationshipTypeChange: (String) -> Unit,
    onRelationshipMenuExpandedChange: (Boolean) -> Unit,
    isSaving: Boolean,
    onCreateRelationship: () -> Unit,
    onClose: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(IrminsulSpacing.md),
            verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Entity details", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = onClose) { Text("Close") }
            }
            Text(entity.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(entity.type.name.lowercase().replace('_', ' '), color = MaterialTheme.colorScheme.primary)
            entity.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            Text(
                "Source: " + entity.provenance.sourceType.name.lowercase().replace('_', ' '),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text("Relationships", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (relationships.isEmpty()) {
                Text("No relationships recorded yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                relationships.forEach { relationship ->
                    val otherId = if (relationship.fromEntityId == entity.id) relationship.toEntityId else relationship.fromEntityId
                    val other = entities.firstOrNull { it.id == otherId }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            relationship.type.name.lowercase().replace('_', ' ') + " · " +
                                (if (relationship.fromEntityId == entity.id) "to " else "from ") +
                                (other?.name ?: "Unavailable entity"),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            relationship.provenance.sourceType.name.lowercase().replace('_', ' ') +
                                " · " + relationship.status.name.lowercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            val availableTargets = entities.filter { it.id != entity.id }
            if (availableTargets.isNotEmpty()) {
                Text("Link another entity", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = { onTargetMenuExpandedChange(true) }) {
                    Text(availableTargets.firstOrNull { it.id == targetEntityId }?.name ?: "Choose entity")
                }
                DropdownMenu(
                    expanded = targetMenuExpanded,
                    onDismissRequest = { onTargetMenuExpandedChange(false) }
                ) {
                    availableTargets.forEach { target ->
                        DropdownMenuItem(
                            text = { Text(target.name) },
                            onClick = { onTargetEntityChange(target.id); onTargetMenuExpandedChange(false) }
                        )
                    }
                }
                TextButton(onClick = { onRelationshipMenuExpandedChange(true) }) {
                    Text("Relationship: " + relationshipTypeName.lowercase().replace('_', ' '))
                }
                DropdownMenu(
                    expanded = relationshipMenuExpanded,
                    onDismissRequest = { onRelationshipMenuExpandedChange(false) }
                ) {
                    KnowledgeRelationshipType.entries.forEach { type ->
                        DropdownMenuItem(
                            text = { Text(type.name.lowercase().replace('_', ' ')) },
                            onClick = { onRelationshipTypeChange(type.name); onRelationshipMenuExpandedChange(false) }
                        )
                    }
                }
                Button(
                    onClick = onCreateRelationship,
                    enabled = targetEntityId.isNotBlank() && !isSaving
                ) { Text("Save relationship") }
            }
        }
    }
}
