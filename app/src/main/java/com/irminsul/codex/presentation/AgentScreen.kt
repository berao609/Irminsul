package com.irminsul.codex.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.irminsul.codex.domain.agent.AgentProfile
import com.irminsul.codex.domain.agent.AgentRun
import com.irminsul.codex.domain.agent.AgentRunStatus
import com.irminsul.codex.domain.agent.AgentExecutionStepStatus
import com.irminsul.codex.presentation.viewmodel.AgentViewModel
import com.irminsul.codex.presentation.viewmodel.AgentExecutionStepSummary
import com.irminsul.codex.presentation.viewmodel.AutomationViewModel

@Composable
fun AgentScreen(viewModel: AgentViewModel, automationViewModel: AutomationViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var name by rememberSaveable { mutableStateOf("") }
    var role by rememberSaveable { mutableStateOf("") }
    var instructions by rememberSaveable { mutableStateOf("") }
    var editingAgent by remember { mutableStateOf<AgentProfile?>(null) }
    var deletingAgent by remember { mutableStateOf<AgentProfile?>(null) }
    var runningAgent by remember { mutableStateOf<AgentProfile?>(null) }
    var expandedRunId by rememberSaveable { mutableStateOf<String?>(null) }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.md)) {
        Column(verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
            Text("Agents", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text("Create focused assistants with clear roles and operating instructions. Agents can use the shared Irminsul tools; every write or local-content share requires your approval. Memory and knowledge search remain opt-in for each run.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
                Text("Create an agent", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(name, { name = it.take(AgentProfile.MAX_NAME_CHARS) }, modifier = Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
                OutlinedTextField(role, { role = it.take(AgentProfile.MAX_ROLE_CHARS) }, modifier = Modifier.fillMaxWidth(), label = { Text("Role") }, singleLine = true)
                OutlinedTextField(instructions, { instructions = it.take(AgentProfile.MAX_INSTRUCTION_CHARS) }, modifier = Modifier.fillMaxWidth(), label = { Text("Operating instructions") }, minLines = 3)
                Button(onClick = {
                    viewModel.createAgent(name, role, instructions)
                    name = ""; role = ""; instructions = ""
                }, enabled = name.isNotBlank() && role.isNotBlank() && instructions.isNotBlank() && !state.isSaving) {
                    Text("Create agent")
                }
            }
        }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Your agents", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = viewModel::refresh, enabled = !state.isLoading) { Text("Refresh") }
        }
        if (state.isLoading && state.agents.isEmpty()) Text("Loading agents…")
        else if (state.agents.isEmpty()) Text("No agents yet. Create one with a focused role and instructions.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        state.agents.forEach { agent ->
            AgentCard(
                agent = agent,
                running = state.runningAgentId == agent.id,
                enabled = !state.isSaving,
                onRun = { runningAgent = agent },
                onEdit = { editingAgent = agent },
                onDelete = { deletingAgent = agent }
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Recent runs", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(state.runs.size.toString(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (state.runs.isEmpty()) {
            Text("Agent run history will appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            state.runs.forEach { run ->
                val expanded = expandedRunId == run.id
                AgentRunCard(
                    run = run,
                    agentName = state.agents.firstOrNull { it.id == run.agentId }?.name ?: "Agent",
                    expanded = expanded,
                    steps = state.stepsByRun[run.id].orEmpty(),
                    loadingSteps = state.loadingStepsForRun == run.id,
                    stepError = state.stepHistoryErrors[run.id],
                    resumeEnabled = !state.isSaving,
                    onResumeStep = viewModel::resumeRecoveredStep,
                    onReconcileStep = viewModel::reconcileUnknownEffect,
                    onToggleDetails = {
                        expandedRunId = if (expanded) null else run.id
                        if (!expanded) viewModel.loadRunSteps(run.id)
                    }
                )
            }
        }
        AutomationWorkspaceSection(viewModel = automationViewModel, agents = state.agents)
    }

    editingAgent?.let { agent ->
        AgentEditDialog(agent, !state.isSaving, onDismiss = { editingAgent = null }) { updatedName, updatedRole, updatedInstructions, enabled ->
            viewModel.updateAgent(agent, updatedName, updatedRole, updatedInstructions, enabled)
            editingAgent = null
        }
    }
    deletingAgent?.let { agent ->
        AlertDialog(
            onDismissRequest = { deletingAgent = null },
            title = { Text("Delete agent?") },
            text = { Text("Delete “${agent.name}” and its local run history? This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = { viewModel.deleteAgent(agent); deletingAgent = null }, enabled = !state.isSaving) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deletingAgent = null }) { Text("Cancel") } }
        )
    }
    runningAgent?.let { agent ->
        AgentRunDialog(agent, state.runningAgentId == agent.id, onDismiss = { runningAgent = null }) { prompt, includeMemory, includeKnowledge ->
            viewModel.runAgent(agent, prompt, includeMemory, includeKnowledge)
            runningAgent = null
        }
    }
    state.pendingToolConfirmation?.let { pending ->
        AlertDialog(
            onDismissRequest = { viewModel.respondToToolConfirmation(false) },
            title = { Text("Agent tool approval") },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)
                ) {
                    Text("${pending.toolId} is requesting permission to run.", fontWeight = FontWeight.SemiBold)
                    Text(pending.summary)
                    Text("The agent will continue only after you approve or deny this exact request.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = { TextButton(onClick = { viewModel.respondToToolConfirmation(true) }) { Text("Approve") } },
            dismissButton = { TextButton(onClick = { viewModel.respondToToolConfirmation(false) }) { Text("Deny") } }
        )
    }
}

@Composable
private fun AgentCard(
    agent: AgentProfile,
    running: Boolean,
    enabled: Boolean,
    onRun: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(agent.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(agent.role, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                Text(if (agent.enabled) "Enabled" else "Disabled", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(agent.instructions, style = MaterialTheme.typography.bodyMedium, maxLines = 3)
            Row(horizontalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                Button(onClick = onRun, enabled = enabled && agent.enabled && !running) { Text(if (running) "Running…" else "Run task") }
                TextButton(onClick = onEdit, enabled = enabled) { Text("Edit") }
                TextButton(onClick = onDelete, enabled = enabled) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@Composable
private fun AgentRunCard(
    run: AgentRun,
    agentName: String,
    expanded: Boolean,
    steps: List<AgentExecutionStepSummary>,
    loadingSteps: Boolean,
    stepError: String?,
    resumeEnabled: Boolean,
    onResumeStep: (String) -> Unit,
    onReconcileStep: (String) -> Unit,
    onToggleDetails: () -> Unit
) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
            Text(agentName, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(run.prompt, style = MaterialTheme.typography.titleSmall, maxLines = 2)
            Text(run.status.name.lowercase().replace('_', ' '), style = MaterialTheme.typography.labelMedium, color = when (run.status) {
                AgentRunStatus.COMPLETED -> MaterialTheme.colorScheme.primary
                AgentRunStatus.FAILED, AgentRunStatus.REJECTED, AgentRunStatus.LEASE_EXPIRED -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            })
            run.result?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            TextButton(onClick = onToggleDetails) {
                Text(if (expanded) "Hide execution details" else "Execution details")
            }
            if (expanded) {
                when {
                    loadingSteps -> Text("Loading execution details…", style = MaterialTheme.typography.bodySmall)
                    stepError != null -> Text(stepError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    steps.isEmpty() -> Text("No tool-call checkpoints were recorded for this run.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> Column(verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                        steps.forEach { step ->
                            Column(
                                Modifier.fillMaxWidth().padding(start = IrminsulSpacing.sm),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text("Step ${step.sequence + 1} · ${step.toolName}", style = MaterialTheme.typography.labelLarge)
                                Text(step.status.name.lowercase().replace('_', ' '), style = MaterialTheme.typography.bodySmall, color = when (step.status) {
                                    AgentExecutionStepStatus.SUCCEEDED, AgentExecutionStepStatus.OUTCOME_CONFIRMED_SUCCESS -> MaterialTheme.colorScheme.primary
                                    AgentExecutionStepStatus.FAILED, AgentExecutionStepStatus.REJECTED,
                                    AgentExecutionStepStatus.LEASE_EXPIRED, AgentExecutionStepStatus.OUTCOME_UNKNOWN,
                                    AgentExecutionStepStatus.OUTCOME_CONFIRMED_FAILURE -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                })
                                if (step.hasMutationBeforeImage) {
                                    Text("Encrypted mutation snapshot recorded", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (step.status == AgentExecutionStepStatus.OUTCOME_UNKNOWN) {
                                    Text("Effect outcome requires reconciliation; it was not assumed successful.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                }
                                    TextButton(onClick = { onReconcileStep(step.id) }, enabled = resumeEnabled) {
                                        Text("Check external outcome")
                                    }
                                if (step.status == AgentExecutionStepStatus.OUTCOME_CONFIRMED_SUCCESS) {
                                    Text("External effect independently confirmed by its adapter.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                }
                                if (step.status == AgentExecutionStepStatus.OUTCOME_CONFIRMED_FAILURE) {
                                    Text("External effect independently confirmed as failed by its adapter.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                }
                                if (step.status == AgentExecutionStepStatus.RECOVERY_PENDING) {
                                    Text("Local idempotent operation requires fresh authorization, current-state validation, and renewed approval before replay.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    TextButton(onClick = { onResumeStep(step.id) }, enabled = resumeEnabled) {
                                        Text("Review and resume")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentEditDialog(
    agent: AgentProfile,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String, String, Boolean) -> Unit
) {
    var name by rememberSaveable(agent.id) { mutableStateOf(agent.name) }
    var role by rememberSaveable(agent.id) { mutableStateOf(agent.role) }
    var instructions by rememberSaveable(agent.id) { mutableStateOf(agent.instructions) }
    var active by rememberSaveable(agent.id) { mutableStateOf(agent.enabled) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit agent") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(role, { role = it }, label = { Text("Role") }, singleLine = true)
                OutlinedTextField(instructions, { instructions = it }, label = { Text("Operating instructions") }, minLines = 3)
                Row {
                    Checkbox(checked = active, onCheckedChange = { active = it })
                    Text("Agent enabled", modifier = Modifier.padding(top = 12.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, role, instructions, active) }, enabled = enabled && name.isNotBlank() && role.isNotBlank() && instructions.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun AgentRunDialog(
    agent: AgentProfile,
    running: Boolean,
    onDismiss: () -> Unit,
    onRun: (String, Boolean, Boolean) -> Unit
) {
    var prompt by rememberSaveable(agent.id) { mutableStateOf("") }
    var includeMemory by rememberSaveable(agent.id) { mutableStateOf(false) }
    var includeKnowledge by rememberSaveable(agent.id) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Run ${agent.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
                Text("This run sends your task and the agent instructions to the configured AI provider. Local sources stay off unless you enable them. The agent can then call the corresponding read-only search tools.")
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Checkbox(checked = includeMemory, onCheckedChange = { includeMemory = it }, enabled = !running)
                    Column(Modifier.weight(1f)) {
                        Text("Allow local memory search", style = MaterialTheme.typography.labelLarge)
                        Text("Shares matching encrypted memories with the provider for this run.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Checkbox(checked = includeKnowledge, onCheckedChange = { includeKnowledge = it }, enabled = !running)
                    Column(Modifier.weight(1f)) {
                        Text("Allow knowledge graph search", style = MaterialTheme.typography.labelLarge)
                        Text("Shares matching entities and relationships with provenance for this run.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                OutlinedTextField(prompt, { prompt = it.take(AgentRun.MAX_PROMPT_CHARS) }, label = { Text("Task") }, minLines = 3)
            }
        },
        confirmButton = {
            TextButton(onClick = { onRun(prompt, includeMemory, includeKnowledge) }, enabled = !running && prompt.isNotBlank()) { Text("Run") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
