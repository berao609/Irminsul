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
import com.irminsul.codex.domain.project.Project
import com.irminsul.codex.domain.project.ProjectStatus
import com.irminsul.codex.domain.project.ProjectTask
import com.irminsul.codex.domain.project.ProjectTaskPriority
import com.irminsul.codex.domain.project.ProjectTaskStatus
import com.irminsul.codex.presentation.viewmodel.ProjectViewModel

@Composable
fun ProjectScreen(viewModel: ProjectViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var projectName by rememberSaveable { mutableStateOf("") }
    var projectDescription by rememberSaveable { mutableStateOf("") }
    var taskTitle by rememberSaveable { mutableStateOf("") }
    var taskDescription by rememberSaveable { mutableStateOf("") }
    var priorityName by rememberSaveable { mutableStateOf(ProjectTaskPriority.NORMAL.name) }
    var priorityMenuExpanded by rememberSaveable { mutableStateOf(false) }
    val selectedProject = state.selectedProject

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = IrminsulSpacing.lg, vertical = IrminsulSpacing.md),
        verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.md)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                Text("Projects", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Text("Turn goals into manageable work. Projects and tasks are stored encrypted on this device.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (selectedProject == null) {
            item {
                SectionCard("Create a project") {
                    OutlinedTextField(value = projectName, onValueChange = { projectName = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Project name") }, singleLine = true)
                    OutlinedTextField(value = projectDescription, onValueChange = { projectDescription = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Description (optional)") }, minLines = 2, maxLines = 4)
                    Button(onClick = { viewModel.createProject(projectName, projectDescription); projectName = ""; projectDescription = "" }, enabled = projectName.isNotBlank() && !state.isSaving) {
                        Text(if (state.isSaving) "Saving…" else "Create project")
                    }
                }
            }
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Your projects", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = viewModel::refresh, enabled = !state.isLoading) { Text("Refresh") }
                }
            }
            state.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
            state.message?.let { item { Text(it, color = MaterialTheme.colorScheme.primary) } }
            when {
                state.isLoading && state.projects.isEmpty() -> item { Text("Loading projects…") }
                state.projects.isEmpty() -> item { Text("No projects yet. Create one to start organizing tasks and progress.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                else -> items(state.projects, key = { it.id }) { project -> ProjectCard(project) { viewModel.selectProject(project.id) } }
            }
        } else {
            item {
                TextButton(onClick = viewModel::closeProject) { Text("← All projects") }
                Column(verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                    Text(selectedProject.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    selectedProject.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Text(selectedProject.status.name.lowercase().replace('_', ' '), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Row(horizontalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
                        ProjectStatus.entries.filter { it != ProjectStatus.ARCHIVED }.forEach { status ->
                            TextButton(onClick = { viewModel.updateProjectStatus(status) }, enabled = !state.isSaving) { Text(status.name.lowercase().replace('_', ' ')) }
                        }
                    }
                }
            }
            item {
                SectionCard("Add a task") {
                    OutlinedTextField(value = taskTitle, onValueChange = { taskTitle = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Task title") }, singleLine = true)
                    OutlinedTextField(value = taskDescription, onValueChange = { taskDescription = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Details (optional)") }, minLines = 2, maxLines = 4)
                    TextButton(onClick = { priorityMenuExpanded = true }) { Text("Priority: " + priorityName.lowercase()) }
                    DropdownMenu(expanded = priorityMenuExpanded, onDismissRequest = { priorityMenuExpanded = false }) {
                        ProjectTaskPriority.entries.forEach { priority ->
                            DropdownMenuItem(text = { Text(priority.name.lowercase()) }, onClick = { priorityName = priority.name; priorityMenuExpanded = false })
                        }
                    }
                    Button(onClick = { viewModel.createTask(taskTitle, taskDescription, ProjectTaskPriority.valueOf(priorityName)); taskTitle = ""; taskDescription = "" }, enabled = taskTitle.isNotBlank() && !state.isSaving) {
                        Text(if (state.isSaving) "Saving…" else "Add task")
                    }
                }
            }
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Tasks", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(state.tasks.size.toString(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            state.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
            state.message?.let { item { Text(it, color = MaterialTheme.colorScheme.primary) } }
            if (state.tasks.isEmpty()) {
                item { Text("No tasks yet. Add the next actionable step above.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            } else {
                items(state.tasks, key = { it.id }) { task ->
                    TaskCard(task, onAdvance = { viewModel.cycleTaskStatus(task) }, onDelete = { viewModel.deleteTask(task) }, enabled = !state.isSaving)
                }
            }
        }
    }
}

@Composable
private fun ProjectCard(project: Project, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(modifier = Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(project.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            project.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 2) }
            Text(project.status.name.lowercase().replace('_', ' '), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun TaskCard(task: ProjectTask, onAdvance: () -> Unit, onDelete: () -> Unit, enabled: Boolean) {
    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(modifier = Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.xs)) {
            Text(task.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            task.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(task.status.name.lowercase().replace('_', ' ') + " · " + task.priority.name.lowercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = onAdvance, enabled = enabled) { Text(if (task.status == ProjectTaskStatus.COMPLETED) "Reopen" else "Advance") }
            }
            TextButton(onClick = onDelete, enabled = enabled) { Text("Delete task", color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable Column.() -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(modifier = Modifier.fillMaxWidth().padding(IrminsulSpacing.md), verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content(this)
        }
    }
}
