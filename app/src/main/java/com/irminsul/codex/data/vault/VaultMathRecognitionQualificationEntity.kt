package com.irminsul.codex.data.vault

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Qualification details stay encrypted; indexed columns contain only exact routing identity and expiry. */
@Entity(
    tableName = "vault_math_recognition_qualifications",
    indices = [
        Index(value = ["providerId", "modelId", "profile", "evaluatedAtEpochMillis"]),
        Index(value = ["expiresAtEpochMillis"])
    ]
)
data class VaultMathRecognitionQualificationEntity(
    @PrimaryKey val qualificationId: String,
    val providerId: String,
    val modelId: String,
    val profile: String,
    val evaluatedAtEpochMillis: Long,
    val expiresAtEpochMillis: Long,
    val encryptedPayload: String
)
