package com.irminsul.codex.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.irminsul.codex.domain.assistant.AssistantContextEnvelope
import com.irminsul.codex.domain.assistant.AssistantToolDefinition
import com.irminsul.codex.domain.assistant.AssistantContextDataState
import com.irminsul.codex.domain.assistant.AssistantContextSection
import com.irminsul.codex.domain.model.StructuredData

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiAssistantSheet(
    sheetState: SheetState,
    context: AssistantContextEnvelope?,
    registeredTools: List<AssistantToolDefinition> = emptyList(),
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppIcon(AppIconName.AI_ASSISTANT, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Irminsul AI", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Close") }
            }
            context?.let { envelope ->
                val characterSection = envelope.sections.firstOrNull {
                    it.section == AssistantContextSection.CHARACTER_BUILD
                }
                val resultSection = envelope.sections.firstOrNull {
                    it.section == AssistantContextSection.DETERMINISTIC_RESULTS
                }
                val inventorySection = envelope.sections.firstOrNull {
                    it.section == AssistantContextSection.MATERIAL_INVENTORY
                }
                val activeState = envelope.sections.firstOrNull {
                    it.section == AssistantContextSection.ACTIVE_WORKING_STATE
                }
                val rosterSection = envelope.sections.firstOrNull {
                    it.section == AssistantContextSection.OWNED_ROSTER
                }
                val selectedCount = (
                    activeState?.payload?.fields?.get("selectedCount") as? StructuredData.NumberValue
                )?.value
                val selectedName = (
                    activeState?.payload?.fields?.get("selectedItemName") as? StructuredData.StringValue
                )?.value ?: (
                    activeState?.payload?.fields?.get("selectedCharacterName") as? StructuredData.StringValue
                )?.value
                val featureLabel = when (envelope.activeFeatureId) {
                    "character-details" -> "Character Details"
                    "enhancement-calculator" -> "Enhancement Calculator"
                    "lineup-simulator" -> "Lineup Simulator"
                    else -> envelope.activeDestination
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Current screen context", fontWeight = FontWeight.SemiBold)
                        Text(
                            selectedName?.let { "$it · $featureLabel" } ?: featureLabel,
                            fontSize = 13.sp
                        )
                        Text(
                            when (envelope.activeFeatureId) {
                                "character-details" -> when (characterSection?.state) {
                                    AssistantContextDataState.AVAILABLE -> "Character data is available."
                                    AssistantContextDataState.STALE -> "Character data is stale. The saved snapshot is being used."
                                    AssistantContextDataState.PARTIAL -> "Character data is partial."
                                    AssistantContextDataState.MISSING -> "Character data is missing from the saved snapshot."
                                    AssistantContextDataState.UNAVAILABLE -> "Character data is unavailable."
                                    AssistantContextDataState.FAILED -> "Character data retrieval failed."
                                    null -> "Character data was not attached."
                                }
                                "enhancement-calculator" -> when (resultSection?.state) {
                                    AssistantContextDataState.AVAILABLE -> "Deterministic material requirements are available."
                                    AssistantContextDataState.PARTIAL -> "The calculated material result is partial."
                                    AssistantContextDataState.FAILED -> resultSection.message ?: "The calculation failed."
                                    AssistantContextDataState.UNAVAILABLE -> "No completed material calculation is available yet."
                                    AssistantContextDataState.MISSING -> "The material calculation is missing."
                                    AssistantContextDataState.STALE -> "The material calculation is stale."
                                    null -> "No calculation result was attached."
                                }
                                "lineup-simulator" -> when (rosterSection?.state) {
                                    AssistantContextDataState.AVAILABLE -> "Your owned roster is available."
                                    AssistantContextDataState.STALE -> "The lineup uses a previously retrieved roster."
                                    AssistantContextDataState.PARTIAL -> "The owned roster or selected lineup is partial."
                                    AssistantContextDataState.MISSING -> "The owned roster is missing."
                                    AssistantContextDataState.UNAVAILABLE -> "The owned roster is unavailable."
                                    AssistantContextDataState.FAILED -> rosterSection.message ?: "Roster retrieval failed."
                                    null -> "No owned roster was attached."
                                }
                                else -> "Current feature context is attached."
                            },
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (envelope.activeFeatureId == "lineup-simulator") {
                            Text(
                                "Selected lineup: ${selectedCount ?: "unknown"}/4 characters.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (envelope.activeFeatureId == "enhancement-calculator") {
                            Text(
                                when (inventorySection?.state) {
                                    AssistantContextDataState.AVAILABLE -> "Owned-material quantities are available."
                                    AssistantContextDataState.PARTIAL -> "Some owned-material quantities are not loaded."
                                    AssistantContextDataState.MISSING -> "No owned-material quantities are recorded."
                                    AssistantContextDataState.UNAVAILABLE -> "Owned-material quantities are unavailable."
                                    AssistantContextDataState.STALE -> "Owned-material quantities are stale."
                                    AssistantContextDataState.FAILED -> inventorySection.message ?: "Material inventory lookup failed."
                                    null -> "Material inventory was not attached."
                                },
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            "Captured locally for this session. It is not sent to a provider in this build.",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Card(
                modifier = Modifier.fillMaxWidth().heightIn(min = 280.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.Start
                ) {
                    Text("Your account-aware assistant", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Ask about your characters, builds, teams, and progression priorities.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (registeredTools.isNotEmpty()) {
                        Text("Registered calculator actions", fontWeight = FontWeight.SemiBold)
                        registeredTools.forEach { tool ->
                            Text(
                                tool.id,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(tool.description, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Text(
                        "The chat interface is ready for the AI integration. A provider is not connected yet, so responses are not active in this build.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            ) {
                Text(
                    "AI chat will be available after provider setup",
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp
                )
            }
            Text(
                "Your HoYoLAB authentication cookies will never be sent to an AI provider.",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
