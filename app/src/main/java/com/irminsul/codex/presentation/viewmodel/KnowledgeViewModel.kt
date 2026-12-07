package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.irminsul.codex.domain.knowledge.KnowledgeEntity
import com.irminsul.codex.domain.knowledge.KnowledgeEntityType
import com.irminsul.codex.domain.knowledge.KnowledgeGraphRepository
import com.irminsul.codex.domain.knowledge.KnowledgeProvenance
import com.irminsul.codex.domain.knowledge.KnowledgeRelationship
import com.irminsul.codex.domain.knowledge.KnowledgeRelationshipStatus
import com.irminsul.codex.domain.knowledge.KnowledgeRelationshipType
import com.irminsul.codex.domain.knowledge.KnowledgeSourceType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class KnowledgeUiState(
    val entities: List<KnowledgeEntity> = emptyList(),
    val selectedEntity: KnowledgeEntity? = null,
    val selectedRelationships: List<KnowledgeRelationship> = emptyList(),
    val searchQuery: String = "",
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val error: String? = null,
    val message: String? = null
) {
    val visibleEntities: List<KnowledgeEntity>
        get() {
            val terms = searchQuery.trim().lowercase().split(Regex("\\s+")).filter(String::isNotBlank)
            return if (terms.isEmpty()) entities else entities.filter { entity ->
                val searchable = listOfNotNull(entity.name, entity.description)
                    .joinToString(" ").lowercase()
                terms.all { term -> searchable.contains(term) }
            }
        }
}

/** Local, bounded knowledge browsing. Search decrypts only the latest 200 entities in memory. */
class KnowledgeViewModel(
    private val repository: KnowledgeGraphRepository
) : ViewModel() {
    private val _uiState = MutableStateFlow(KnowledgeUiState())
    val uiState: StateFlow<KnowledgeUiState> = _uiState.asStateFlow()

    init { refresh() }

    fun refresh() {
        if (_uiState.value.isLoading) return
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            try {
                val entities = repository.recentEntities(KnowledgeGraphRepository.MAX_PAGE_SIZE)
                _uiState.update { current ->
                    current.copy(
                        entities = entities,
                        selectedEntity = current.selectedEntity?.let { selected ->
                            entities.firstOrNull { it.id == selected.id } ?: selected
                        },
                        isLoading = false
                    )
                }
                _uiState.value.selectedEntity?.id?.let(::selectEntity)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(isLoading = false, error = "Could not load your encrypted knowledge. No data was changed.")
                }
            }
        }
    }

    fun search(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun createEntity(name: String, description: String, type: KnowledgeEntityType) {
        val cleanName = name.trim()
        val cleanDescription = description.trim().ifEmpty { null }
        if (cleanName.isEmpty() || _uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, error = null, message = null) }
        viewModelScope.launch {
            try {
                val now = System.currentTimeMillis()
                val entity = KnowledgeEntity(
                    id = UUID.randomUUID().toString(),
                    type = type,
                    name = cleanName,
                    description = cleanDescription,
                    createdAtEpochMillis = now,
                    updatedAtEpochMillis = now,
                    provenance = KnowledgeProvenance(
                        sourceType = KnowledgeSourceType.USER_CONFIRMED,
                        sourceId = "manual-knowledge-entry",
                        capturedAtEpochMillis = now
                    )
                )
                repository.createEntity(entity)
                _uiState.update { it.copy(isSaving = false, message = "Knowledge entity saved on this device.") }
                refresh()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(isSaving = false, error = "Could not save this entity. Existing knowledge was not changed.") }
            }
        }
    }

    fun selectEntity(id: String) {
        viewModelScope.launch {
            try {
                val entity = repository.getEntity(id) ?: return@launch
                val relationships = repository.relationshipsForEntity(id)
                _uiState.update {
                    it.copy(selectedEntity = entity, selectedRelationships = relationships, error = null)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(error = "Could not open this entity or its relationships.") }
            }
        }
    }

    fun createRelationship(targetEntityId: String, type: KnowledgeRelationshipType) {
        val source = _uiState.value.selectedEntity ?: return
        if (targetEntityId == source.id || _uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, error = null, message = null) }
        viewModelScope.launch {
            try {
                val now = System.currentTimeMillis()
                repository.createRelationship(
                    KnowledgeRelationship(
                        id = UUID.randomUUID().toString(),
                        fromEntityId = source.id,
                        toEntityId = targetEntityId,
                        type = type,
                        status = KnowledgeRelationshipStatus.ACTIVE,
                        provenance = KnowledgeProvenance(
                            sourceType = KnowledgeSourceType.USER_CONFIRMED,
                            sourceId = "manual-knowledge-link",
                            capturedAtEpochMillis = now
                        ),
                        recordedAtEpochMillis = now,
                        validFromEpochMillis = now
                    )
                )
                _uiState.update { it.copy(isSaving = false, message = "Relationship saved.") }
                selectEntity(source.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(isSaving = false, error = "Could not save this relationship. Check that both entities still exist.") }
            }
        }
    }

    fun closeEntity() {
        _uiState.update { it.copy(selectedEntity = null, selectedRelationships = emptyList(), message = null, error = null) }
    }

    class Factory(private val repository: KnowledgeGraphRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(KnowledgeViewModel::class.java)) {
                "Unknown ViewModel class: " + modelClass.name
            }
            return KnowledgeViewModel(repository) as T
        }
    }
}
