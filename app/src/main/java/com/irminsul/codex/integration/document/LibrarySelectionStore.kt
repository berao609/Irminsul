package com.irminsul.codex.integration.document

import android.content.Context
import com.irminsul.codex.domain.document.LibrarySelection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Durable device-local allowlist for imported Library records shared with Assistant. */
class LibrarySelectionStore(context: Context) : LibrarySelection {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val lock = Any()
    private val mutableSelections = MutableStateFlow(readFromDisk())
    override val selections: StateFlow<Set<String>> = mutableSelections.asStateFlow()

    override fun selectedIds(): Set<String> = synchronized(lock) { mutableSelections.value.toSet() }

    override fun setSelected(documentId: String, selected: Boolean) {
        require(documentId.isNotBlank() && documentId.length <= MAX_ID_LENGTH)
        synchronized(lock) {
            val current = mutableSelections.value
            val next = current.toMutableSet().apply {
                if (selected) {
                    require(size < MAX_SELECTIONS || documentId in this) { "Select no more than $MAX_SELECTIONS Library records." }
                    add(documentId)
                } else remove(documentId)
            }.toSet()
            persist(next)
        }
    }

    /** Prunes deleted records only after a successful authoritative Library refresh. */
    override fun retainExisting(existingIds: Set<String>) {
        retainExisting(existingIds, selectedIds())
    }

    /** Preserve selections added after a refresh snapshot and never resurrect deselected IDs. */
    override fun retainExisting(existingIds: Set<String>, observedSelectedIds: Set<String>) {
        synchronized(lock) {
            val current = mutableSelections.value
            val selectedAfterSnapshot = current - observedSelectedIds
            val next = current.filter { it in existingIds || it in selectedAfterSnapshot }.toSet()
            if (next != current) persist(next)
        }
    }

    private fun readFromDisk(): Set<String> = preferences.getStringSet(KEY_SELECTED_IDS, emptySet())
        .orEmpty().filter { it.isNotBlank() && it.length <= MAX_ID_LENGTH }.take(MAX_SELECTIONS).toSet()

    private fun persist(value: Set<String>) {
        check(preferences.edit().putStringSet(KEY_SELECTED_IDS, value.toSet()).commit()) {
            "Library selection could not be saved."
        }
        mutableSelections.value = value
    }

    companion object {
        const val MAX_SELECTIONS = 50
        private const val MAX_ID_LENGTH = 256
        private const val PREFERENCES_NAME = "irminsul_library_selection"
        private const val KEY_SELECTED_IDS = "selected_document_ids"
    }
}
