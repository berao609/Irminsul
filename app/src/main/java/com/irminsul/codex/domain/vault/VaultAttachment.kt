package com.irminsul.codex.domain.vault

/** A bounded, provider-backed attachment entry. The URI is opaque and valid only under the vault grant. */
data class VaultAttachment(
    val documentId: String,
    val displayName: String,
    val relativePath: String,
    val sizeBytes: Long?,
    val mimeType: String,
    val contentUri: String
)

object VaultAttachmentPolicy {
    private val mimeTypes = mapOf(
        "png" to "image/png", "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "bmp" to "image/bmp",
        "gif" to "image/gif", "webp" to "image/webp",
        "pdf" to "application/pdf", "mp3" to "audio/mpeg", "m4a" to "audio/mp4",
        "wav" to "audio/wav", "ogg" to "audio/ogg", "mp4" to "video/mp4",
        "mov" to "video/quicktime", "webm" to "video/webm", "csv" to "text/csv",
        "json" to "application/json", "tsv" to "text/tab-separated-values",
        "html" to "text/html", "htm" to "text/html", "css" to "text/css",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "xls" to "application/vnd.ms-excel"
    )
    fun mimeType(name: String): String? = mimeTypes[name.substringAfterLast('.', "").lowercase()]
    fun isPreviewable(name: String): Boolean = mimeType(name) != null &&
        name.substringAfterLast('.', "").lowercase() !in setOf("csv", "html", "htm", "css", "tsv", "xlsx", "xls")
}
