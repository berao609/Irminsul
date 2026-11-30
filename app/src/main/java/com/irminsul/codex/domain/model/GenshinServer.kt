package com.irminsul.codex.domain.model

/** Pure UID-to-server mapping shared by presentation and data layers. */
object GenshinServer {
    fun fromUid(uid: String): String? {
        val cleanUid = uid.trim()
        if (cleanUid.isBlank()) return null
        return when {
            cleanUid.startsWith("18") -> "os_asia"
            cleanUid.startsWith("6") -> "os_usa"
            cleanUid.startsWith("7") -> "os_euro"
            cleanUid.startsWith("8") -> "os_asia"
            cleanUid.startsWith("9") -> "os_cht"
            else -> "os_asia"
        }
    }
}
