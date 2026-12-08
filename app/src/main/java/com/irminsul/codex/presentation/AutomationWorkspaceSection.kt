package com.irminsul.codex.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.irminsul.codex.domain.agent.AgentProfile
import com.irminsul.codex.domain.automation.RemoteAutomation
import com.irminsul.codex.domain.automation.RemoteAutomationRun
import com.irminsul.codex.domain.automation.RemoteEventTrigger
import com.irminsul.codex.domain.automation.RemoteEventSource
import com.irminsul.codex.presentation.viewmodel.AutomationViewModel
import java.text.DateFormat
import java.util.Date
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString

@Composable
fun AutomationWorkspaceSection(
    viewModel: AutomationViewModel,
    agents: List<AgentProfile>,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var baseUrl by rememberSaveable { mutableStateOf(state.connection.baseUrl.orEmpty()) }
    var pairingToken by remember { mutableStateOf("") }
    var scheduleName by rememberSaveable { mutableStateOf("") }
    var task by rememberSaveable { mutableStateOf("") }
    var interval by rememberSaveable { mutableStateOf("60") }
    var scheduleConsent by rememberSaveable { mutableStateOf(false) }
    var selectedAgentId by rememberSaveable { mutableStateOf("") }
    var agentMenuExpanded by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<RemoteAutomation?>(null) }
    var editing by remember { mutableStateOf<RemoteAutomation?>(null) }
    var eventName by rememberSaveable { mutableStateOf("") }
    var eventType by rememberSaveable { mutableStateOf("project.completed") }
    var eventMatchFields by rememberSaveable { mutableStateOf("{}") }
    var eventTask by rememberSaveable { mutableStateOf("") }
    var eventConsent by rememberSaveable { mutableStateOf(false) }
    var deletingTrigger by remember { mutableStateOf<RemoteEventTrigger?>(null) }
    var editingTrigger by remember { mutableStateOf<RemoteEventTrigger?>(null) }
    var eventSourceName by rememberSaveable { mutableStateOf("") }
    var eventSourceTypes by rememberSaveable { mutableStateOf("project.completed") }
    var deletingEventSource by remember { mutableStateOf<RemoteEventSource?>(null) }
    var confirmDisconnect by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.connection.paired) {
        if (state.connection.paired) pairingToken = ""
    }
    LaunchedEffect(state.message) {
        when (state.message) {
            "Schedule created on the automation service." -> {
                scheduleName = ""
                task = ""
                scheduleConsent = false
            }
            "Schedule updated on the automation service." -> editing = null
            "Schedule deleted." -> deleting = null
            "Event trigger created on the automation service." -> {
                eventName = ""
                eventType = "project.completed"
                eventMatchFields = "{}"
                eventTask = ""
                eventConsent = false
            }
            "Event trigger updated on the automation service." -> editingTrigger = null
            "Event trigger deleted." -> deletingTrigger = null
            "Event source credential created. Copy it now; it cannot be shown again." -> {
                eventSourceName = ""
                eventSourceTypes = "project.completed"
            }
            "Event source revoked." -> deletingEventSource = null
            "Automation service disconnected from this device." -> confirmDisconnect = false
        }
    }

    val selectedAgent = agents.firstOrNull { it.id == selectedAgentId && it.enabled } ?: agents.firstOrNull { it.enabled }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.md)) {
        Text("Automation service", style = MaterialTheme.typography.titleLarge)
        Text(
            "Schedules run on your connected backend, not on this phone. The backend worker currently performs one read-only AI response per run.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (!state.connection.paired) {
            Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
                    Text("Pair this device", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = baseUrl, onValueChange = { baseUrl = it },
                        modifier = Modifier.fillMaxWidth(), label = { Text("Automation service URL") },
                        placeholder = { Text("https://automation.example.com") }, singleLine = true,
                        enabled = !state.isSaving
                    )
                    OutlinedTextField(
                        value = pairingToken, onValueChange = { pairingToken = it },
                        modifier = Modifier.fillMaxWidth(), label = { Text("Pairing token") },
                        visualTransformation = PasswordVisualTransformation(), singleLine = true,
                        enabled = !state.isSaving
                    )
                    Button(
                        onClick = {
                            viewModel.pair(baseUrl, pairingToken)
                        },
                        enabled = !state.isSaving && baseUrl.isNotBlank() && pairingToken.isNotBlank()
                    ) { Text(if (state.isSaving) "Pairing…" else "Pair device") }
                    Text(
                        "Use the HTTPS address and pairing secret configured by the server administrator. The returned device credential is encrypted with Android Keystore.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                    Text("Connected", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    Text(state.connection.baseUrl.orEmpty(), style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { confirmDisconnect = true }, enabled = !state.isSaving) { Text("Disconnect this device") }
                }
            }

            Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
                    Text("Create a schedule", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(scheduleName, { scheduleName = it.take(80) }, modifier = Modifier.fillMaxWidth(), label = { Text("Schedule name") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
                        Column(Modifier.weight(1f)) {
                            Text(selectedAgent?.name ?: "No enabled agent", style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = { agentMenuExpanded = true }, enabled = agents.any { it.enabled }) { Text("Choose agent") }
                            DropdownMenu(expanded = agentMenuExpanded, onDismissRequest = { agentMenuExpanded = false }) {
                                agents.filter { it.enabled }.forEach { agent ->
                                    DropdownMenuItem(text = { Text(agent.name) }, onClick = {
                                        selectedAgentId = agent.id
                                        agentMenuExpanded = false
                                    })
                                }
                            }
                        }
                        OutlinedTextField(
                            value = interval, onValueChange = { interval = it.filter(Char::isDigit).take(5) },
                            modifier = Modifier.weight(1f), label = { Text("Every (minutes)") }, singleLine = true
                        )
                    }
                    OutlinedTextField(task, { task = it.take(AgentProfile.MAX_INSTRUCTION_CHARS) }, modifier = Modifier.fillMaxWidth(), label = { Text("Scheduled task") }, minLines = 3)
                    Text("Minimum 15 minutes; maximum 7 days. The agent's role and instructions are copied into the schedule when it is created.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        "Each scheduled run sends this complete prompt to the connected backend. The backend stores it encrypted and forwards it to the configured AI provider. Provider-side processing and retention follow that provider's terms.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Checkbox(checked = scheduleConsent, onCheckedChange = { scheduleConsent = it }, enabled = !state.isSaving)
                        Text("I consent to sending this scheduled task to the configured provider.", style = MaterialTheme.typography.bodySmall)
                    }
                    Button(
                        onClick = {
                            selectedAgent?.let { viewModel.create(it, scheduleName, task, interval.toInt()) }
                        },
                        enabled = !state.isSaving && selectedAgent != null && scheduleName.isNotBlank() &&
                            task.isNotBlank() && scheduleConsent && (interval.toIntOrNull() ?: 0) in 15..10080
                    ) { Text("Create schedule") }
                }
            }

            Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
                    Text("Event sources", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Create a separate credential for each external publisher. It can submit only the event types you allow; it cannot read schedules, triggers, runs, or other device data. The secret is shown once.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        eventSourceName, { eventSourceName = it.take(80) },
                        modifier = Modifier.fillMaxWidth(), label = { Text("Source name") }, singleLine = true
                    )
                    OutlinedTextField(
                        eventSourceTypes, { eventSourceTypes = it.take(1800) },
                        modifier = Modifier.fillMaxWidth(), label = { Text("Allowed event types (comma-separated)") },
                        supportingText = { Text("Example: project.completed, project.archived") },
                        minLines = 2
                    )
                    Button(
                        onClick = { viewModel.createEventSource(eventSourceName, eventSourceTypes) },
                        enabled = !state.isSaving && eventSourceName.isNotBlank()
                    ) { Text("Create source credential") }
                    if (state.eventSources.isEmpty()) {
                        Text("No event sources configured.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        state.eventSources.forEach { source ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column(Modifier.weight(1f)) {
                                    Text(source.name, style = MaterialTheme.typography.bodyMedium)
                                    Text("Allowed: " + source.eventTypes.joinToString(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(
                                        if (source.revokedAtEpochSeconds == null) "Active" else "Revoked",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (source.revokedAtEpochSeconds == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                    )
                                }
                                if (source.revokedAtEpochSeconds == null) {
                                    TextButton(onClick = { deletingEventSource = source }, enabled = !state.isSaving) {
                                        Text("Revoke", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
                    Text("Create an event trigger", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Run a task when a paired device sends a matching event. No project, task, or external event source is connected automatically yet. Do not share this device's bearer token with third-party sources; dedicated source credentials are not implemented.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(eventName, { eventName = it.take(80) }, modifier = Modifier.fillMaxWidth(), label = { Text("Trigger name") }, singleLine = true)
                    OutlinedTextField(eventType, { eventType = it.take(80) }, modifier = Modifier.fillMaxWidth(), label = { Text("Event type") }, singleLine = true)
                    OutlinedTextField(
                        eventMatchFields, { eventMatchFields = it.take(2048) },
                        modifier = Modifier.fillMaxWidth(), label = { Text("Exact match fields (JSON object)") },
                        supportingText = { Text("Example: {\"status\":\"completed\"} · Use {} to match every event of this type.") },
                        minLines = 2
                    )
                    OutlinedTextField(eventTask, { eventTask = it.take(AgentProfile.MAX_INSTRUCTION_CHARS) }, modifier = Modifier.fillMaxWidth(), label = { Text("Task when event matches") }, minLines = 3)
                    Text(
                        "Matching event data is included with this task and forwarded to the configured AI provider when a run executes. Event payloads are treated as untrusted context.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Checkbox(checked = eventConsent, onCheckedChange = { eventConsent = it }, enabled = !state.isSaving)
                        Text("I consent to forwarding matching event data and this task to the configured provider.", style = MaterialTheme.typography.bodySmall)
                    }
                    Button(
                        onClick = {
                            selectedAgent?.let {
                                viewModel.createEventTrigger(it, eventName, eventType, eventMatchFields, eventTask, eventConsent)
                            }
                        },
                        enabled = !state.isSaving && selectedAgent != null && eventName.isNotBlank() &&
                            eventTask.isNotBlank() && eventType.matches(Regex("[a-z][a-z0-9_.-]{0,79}")) && eventConsent
                    ) { Text("Create event trigger") }
                }
            }

            Text("Event triggers", style = MaterialTheme.typography.titleMedium)
            if (state.eventTriggers.isEmpty()) {
                Text("No event triggers configured.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                state.eventTriggers.forEach { trigger ->
                    EventTriggerCard(
                        item = trigger,
                        enabled = !state.isSaving,
                        onToggle = { viewModel.setEventTriggerEnabled(trigger, !trigger.enabled) },
                        onEdit = { editingTrigger = trigger },
                        onDelete = { deletingTrigger = trigger }
                    )
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Schedules", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = viewModel::refresh, enabled = !state.isLoading && !state.isSaving) { Text("Refresh") }
            }
            if (state.automations.isEmpty()) {
                Text("No remote schedules yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                state.automations.forEach { item ->
                    AutomationCard(
                        item = item,
                        enabled = !state.isSaving,
                        onToggle = { viewModel.setEnabled(item, !item.enabled) },
                        onRun = { viewModel.runNow(item) },
                        onEdit = { editing = item },
                        onDelete = { deleting = item }
                    )
                }
            }

            Text("Remote run history", style = MaterialTheme.typography.titleMedium)
            if (state.runs.isEmpty()) {
                Text("Scheduled and manual runs will appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                state.runs.forEach { run ->
                    RemoteRunCard(
                        run = run,
                        enabled = !state.isSaving,
                        onCancel = { viewModel.cancel(run) },
                        onApprove = { viewModel.decideApproval(run, true) },
                        onReject = { viewModel.decideApproval(run, false) }
                    )
                }
            }
        }

        if (state.isLoading) Text("Loading automation service…", style = MaterialTheme.typography.bodySmall)
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
    }

    editing?.let { item ->
        AutomationEditDialog(
            item = item,
            enabled = !state.isSaving,
            onDismiss = { editing = null },
            onSave = { updated -> viewModel.update(updated) }
        )
    }

    state.newlyCreatedEventSource?.let { created ->
        val clipboard = LocalClipboardManager.current
        AlertDialog(
            onDismissRequest = { viewModel.dismissNewEventSourceCredential() },
            title = { Text("Copy event-source credential") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
                    Text("This secret is displayed only once. Copy it into the external event publisher now. It is limited to the event types listed below. If it is lost, revoke this source and create a new credential.")
                    Text(created.source.name, style = MaterialTheme.typography.titleSmall)
                    Text("Allowed event types: " + created.source.eventTypes.joinToString())
                    Text(created.accessToken, style = MaterialTheme.typography.bodySmall)
                    Text("Send it as the X-Event-Source-Token header when calling POST /v1/events. Never use your device bearer token for an external source.")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(created.accessToken))
                    viewModel.dismissNewEventSourceCredential()
                }) { Text("Copy and close") }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissNewEventSourceCredential() }) { Text("Close") }
            }
        )
    }

    deletingEventSource?.let { source ->
        AlertDialog(
            onDismissRequest = { deletingEventSource = null },
            title = { Text("Revoke event source?") },
            text = { Text("“${source.name}” will no longer be able to submit events. Existing event runs and history are not deleted.") },
            confirmButton = {
                TextButton(onClick = { viewModel.revokeEventSource(source) }, enabled = !state.isSaving) {
                    Text("Revoke", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deletingEventSource = null }) { Text("Cancel") } }
        )
    }

    editingTrigger?.let { item ->
        EventTriggerEditDialog(
            item = item,
            enabled = !state.isSaving,
            onDismiss = { editingTrigger = null },
            onSave = { updated -> viewModel.updateEventTrigger(updated) }
        )
    }

    deletingTrigger?.let { item ->
        AlertDialog(
            onDismissRequest = { deletingTrigger = null },
            title = { Text("Delete event trigger?") },
            text = { Text("Delete “${item.name}”? Pending runs created by this trigger will be cancelled; existing run history will remain.") },
            confirmButton = {
                TextButton(onClick = { viewModel.deleteEventTrigger(item) }, enabled = !state.isSaving) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deletingTrigger = null }) { Text("Keep") } }
        )
    }

    if (confirmDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            title = { Text("Disconnect this device?") },
            text = { Text("This revokes this device's server access and removes its stored credential. Remote schedules and run history remain on the server.") },
            confirmButton = {
                TextButton(onClick = viewModel::disconnect, enabled = !state.isSaving) {
                    Text("Revoke and disconnect", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text("Keep connected") } }
        )
    }

    deleting?.let { item ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete schedule?") },
            text = { Text("Delete “${item.name}”? Pending runs for this schedule will be cancelled.") },
            confirmButton = {
                TextButton(onClick = { viewModel.delete(item) }, enabled = !state.isSaving) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Keep") } }
        )
    }
}

@Composable
private fun EventTriggerCard(
    item: RemoteEventTrigger,
    enabled: Boolean,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(item.name, style = MaterialTheme.typography.titleMedium)
                Text(if (item.enabled) "Active" else "Paused", color = if (item.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("When: ${item.eventType}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Exact fields: ${item.matchFields}", style = MaterialTheme.typography.bodySmall)
            Text(item.prompt, style = MaterialTheme.typography.bodySmall, maxLines = 3)
            Row(horizontalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                TextButton(onClick = onEdit, enabled = enabled) { Text("Edit") }
                TextButton(onClick = onToggle, enabled = enabled) { Text(if (item.enabled) "Pause" else "Enable") }
                TextButton(onClick = onDelete, enabled = enabled) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@Composable
private fun EventTriggerEditDialog(
    item: RemoteEventTrigger,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onSave: (RemoteEventTrigger) -> Unit
) {
    var name by rememberSaveable(item.id) { mutableStateOf(item.name) }
    var eventType by rememberSaveable(item.id) { mutableStateOf(item.eventType) }
    var matchFields by rememberSaveable(item.id) { mutableStateOf(org.json.JSONObject().apply { item.matchFields.forEach { (key, value) -> put(key, value ?: org.json.JSONObject.NULL) } }.toString()) }
    var prompt by remember(item.id) { mutableStateOf(item.prompt) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit event trigger") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
                OutlinedTextField(name, { name = it.take(80) }, label = { Text("Trigger name") }, singleLine = true)
                OutlinedTextField(eventType, { eventType = it.take(80) }, label = { Text("Event type") }, singleLine = true)
                OutlinedTextField(matchFields, { matchFields = it.take(2048) }, label = { Text("Exact match fields (JSON object)") }, minLines = 2)
                OutlinedTextField(prompt, { prompt = it.take(8_000) }, label = { Text("Complete task prompt") }, minLines = 5)
                Text("Event payload is forwarded as untrusted context when the trigger runs.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val fields = runCatching {
                        val json = org.json.JSONObject(matchFields)
                        require(json.length() <= 20)
                        json.keys().asSequence().associateWith { key ->
                            val value = json.get(key)
                            require(value === org.json.JSONObject.NULL || value is String || value is Number || value is Boolean)
                            if (value === org.json.JSONObject.NULL) null else value
                        }
                    }.getOrNull()
                    if (fields != null) onSave(item.copy(name = name.trim(), eventType = eventType.trim(), matchFields = fields, prompt = prompt.trim()))
                },
                enabled = enabled && name.isNotBlank() && prompt.isNotBlank() &&
                    eventType.matches(Regex("[a-z][a-z0-9_.-]{0,79}")) && prompt.length <= 8_000
            ) { Text("Save changes") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun AutomationCard(
    item: RemoteAutomation,
    enabled: Boolean,
    onToggle: () -> Unit,
    onRun: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(item.name, style = MaterialTheme.typography.titleMedium)
                Text(if (item.enabled) "Active" else "Paused", color = if (item.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("Every ${item.intervalMinutes} minutes · next run ${formatEpoch(item.nextRunAtEpochSeconds)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(item.prompt, style = MaterialTheme.typography.bodySmall, maxLines = 3)
            Row(horizontalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                Button(onClick = onRun, enabled = enabled && item.enabled) { Text("Run now") }
                TextButton(onClick = onEdit, enabled = enabled) { Text("Edit") }
                TextButton(onClick = onToggle, enabled = enabled) { Text(if (item.enabled) "Pause" else "Resume") }
                TextButton(onClick = onDelete, enabled = enabled) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@Composable
private fun AutomationEditDialog(
    item: RemoteAutomation,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onSave: (RemoteAutomation) -> Unit
) {
    var name by rememberSaveable(item.id) { mutableStateOf(item.name) }
    var prompt by remember(item.id) { mutableStateOf(item.prompt) }
    var interval by rememberSaveable(item.id) { mutableStateOf(item.intervalMinutes.toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit remote schedule") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
                OutlinedTextField(name, { name = it.take(80) }, label = { Text("Schedule name") }, singleLine = true)
                OutlinedTextField(prompt, { prompt = it.take(8_000) }, label = { Text("Complete remote prompt") }, minLines = 5)
                OutlinedTextField(interval, { interval = it.filter(Char::isDigit).take(5) }, label = { Text("Every (minutes)") }, singleLine = true)
                Text("This edits the remote prompt snapshot only. It does not update the local agent profile.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(item.copy(name = name.trim(), prompt = prompt.trim(), intervalMinutes = interval.toInt()))
                },
                enabled = enabled && name.isNotBlank() && prompt.isNotBlank() &&
                    prompt.length <= 8_000 && (interval.toIntOrNull() ?: 0) in 15..10080
            ) { Text("Save changes") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun RemoteRunCard(
    run: RemoteAutomationRun,
    enabled: Boolean,
    onCancel: () -> Unit,
    onApprove: () -> Unit,
    onReject: () -> Unit
) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
            Text(run.prompt, style = MaterialTheme.typography.titleSmall, maxLines = 2)
            Text("${run.triggerType} · ${run.status.lowercase().replace('_', ' ')} · attempt ${run.attempt}/${run.maxAttempts}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            run.result?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            run.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            if (run.status == "AWAITING_APPROVAL") run.approvalSummary?.let { summary ->
                Text("Approval required", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
                Text(summary, style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                    Button(onClick = onApprove, enabled = enabled && run.approvalDigest != null) { Text("Approve") }
                    TextButton(onClick = onReject, enabled = enabled && run.approvalDigest != null) { Text("Reject") }
                }
            }
            if (run.status in setOf("PENDING", "RETRY_WAIT", "AWAITING_APPROVAL")) {
                TextButton(onClick = onCancel, enabled = enabled) { Text("Cancel run", color = MaterialTheme.colorScheme.error) }
            }
            Text("Created ${formatEpoch(run.createdAtEpochSeconds)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun formatEpoch(value: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(value * 1000))
