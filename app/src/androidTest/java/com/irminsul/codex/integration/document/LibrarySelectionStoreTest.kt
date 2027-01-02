package com.irminsul.codex.integration.document

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LibrarySelectionStoreTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("irminsul_library_selection", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        context.getSharedPreferences("irminsul_library_selection", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun selectionsSurviveStoreRecreationAndPruneDeletedRecords() {
        val first = LibrarySelectionStore(context)
        first.setSelected("document-a", true)
        first.setSelected("document-b", true)
        val reopened = LibrarySelectionStore(context)
        assertEquals(setOf("document-a", "document-b"), reopened.selectedIds())
        reopened.retainExisting(setOf("document-b", "document-c"))
        assertEquals(setOf("document-b"), LibrarySelectionStore(context).selectedIds())
    }

    @Test
    fun deselectionIsPersistedAndEmptySelectionStaysEmpty() {
        val store = LibrarySelectionStore(context)
        store.setSelected("document-a", true)
        store.setSelected("document-a", false)
        assertTrue(LibrarySelectionStore(context).selectedIds().isEmpty())
    }

    @Test
    fun refreshPruningPreservesSelectionsAddedAfterItsLookupSnapshot() {
        val store = LibrarySelectionStore(context)
        store.setSelected("document-a", true)
        val observedAtRefreshStart = store.selectedIds()
        store.setSelected("document-b", true)

        store.retainExisting(setOf("document-a"), observedAtRefreshStart)

        assertEquals(setOf("document-a", "document-b"), store.selectedIds())
        assertEquals(setOf("document-a", "document-b"), LibrarySelectionStore(context).selectedIds())
    }

    @Test
    fun refreshPruningDoesNotResurrectSelectionRemovedAfterItsLookupSnapshot() {
        val store = LibrarySelectionStore(context)
        store.setSelected("document-a", true)
        val observedAtRefreshStart = store.selectedIds()
        store.setSelected("document-a", false)

        store.retainExisting(setOf("document-a"), observedAtRefreshStart)

        assertTrue(store.selectedIds().isEmpty())
        assertTrue(LibrarySelectionStore(context).selectedIds().isEmpty())
    }

    @Test
    fun selectionLimitIsEnforced() {
        val store = LibrarySelectionStore(context)
        repeat(LibrarySelectionStore.MAX_SELECTIONS) { store.setSelected("document-$it", true) }
        try {
            store.setSelected("overflow", true)
            throw AssertionError("Expected selection limit to be enforced.")
        } catch (_: IllegalArgumentException) {
            assertEquals(LibrarySelectionStore.MAX_SELECTIONS, store.selectedIds().size)
        }
    }
}