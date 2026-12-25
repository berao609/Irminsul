package com.irminsul.codex.domain.document

import kotlinx.coroutines.flow.StateFlow

/** Domain-facing contract for explicit, durable Library record selection. */
interface LibrarySelection {
    val selections: StateFlow<Set<String>>
    fun selectedIds(): Set<String>
    fun setSelected(documentId: String, selected: Boolean)
    fun retainExisting(existingIds: Set<String>)
}
