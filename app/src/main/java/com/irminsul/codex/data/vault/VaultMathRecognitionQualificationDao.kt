package com.irminsul.codex.data.vault

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface VaultMathRecognitionQualificationDao {
    @Query("""
        SELECT * FROM vault_math_recognition_qualifications
        WHERE providerId = :providerId AND modelId = :modelId AND profile = :profile
        ORDER BY evaluatedAtEpochMillis DESC, qualificationId DESC LIMIT 1
    """)
    suspend fun findLatest(
        providerId: String,
        modelId: String,
        profile: String
    ): VaultMathRecognitionQualificationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: VaultMathRecognitionQualificationEntity)

    @Query("DELETE FROM vault_math_recognition_qualifications WHERE expiresAtEpochMillis <= :nowEpochMillis")
    suspend fun deleteExpired(nowEpochMillis: Long): Int

    @Query("DELETE FROM vault_math_recognition_qualifications WHERE qualificationId = :qualificationId")
    suspend fun delete(qualificationId: String): Int
}
