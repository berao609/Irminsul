package com.irminsul.codex.presentation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import com.irminsul.codex.domain.vault.VaultFile

/**
 * Saveable identity for the open vault note. The note body is deliberately not persisted here:
 * restoration must reload the authoritative provider content and revision.
 */
internal data class VaultNoteRestorationState(
    val documentId: MutableState<String?>,
    val relativePath: MutableState<String?>,
    val vaultTreeUri: MutableState<String?>
) {
    fun remember(file: VaultFile, treeUri: String) {
        documentId.value = file.documentId
        relativePath.value = file.relativePath
        vaultTreeUri.value = treeUri
    }

    fun clear() {
        documentId.value = null
        relativePath.value = null
        vaultTreeUri.value = null
    }

    fun resolve(treeUri: String, files: List<VaultFile>): VaultFile? {
        if (vaultTreeUri.value != treeUri) return null
        val id = documentId.value ?: return null
        val path = relativePath.value ?: return null
        return files.singleOrNull { it.documentId == id && it.relativePath == path }
    }

    fun hasIdentity(): Boolean =
        !documentId.value.isNullOrBlank() &&
            !relativePath.value.isNullOrBlank() &&
            !vaultTreeUri.value.isNullOrBlank()
}

@Composable
internal fun rememberVaultNoteRestorationState(): VaultNoteRestorationState =
    VaultNoteRestorationState(
        documentId = rememberSaveable { mutableStateOf<String?>(null) },
        relativePath = rememberSaveable { mutableStateOf<String?>(null) },
        vaultTreeUri = rememberSaveable { mutableStateOf<String?>(null) }
    )
