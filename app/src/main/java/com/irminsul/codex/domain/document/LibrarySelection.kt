package com.irminsul.codex.domain.document

import kotlinx.coroutines.flow.StateFlow

/** Domain-facing contract for explicit, durable Library record selection. */
interface LibrarySelection {
    val selections: StateFlow<Set<String>>
    fun selectedIds(): Set<String>
    fun setSelected(documentId: String, selected: Boolean)
    fun retainExisting(existingIds: Set<String>)

    /**
     * Reconciles only the selected IDs observed by the lookup batch. Implementations
     * should preserve IDs added after that snapshot and must not resurrect deselected IDs.
     */
    fun retainExisting(existingIds: Set<String>, observedSelectedIds: Set<String>) {
        val selectedAfterSnapshot = selectedIds() - observedSelectedIds
        retainExisting(existingIds + selectedAfterSnapshot)
    }
}
