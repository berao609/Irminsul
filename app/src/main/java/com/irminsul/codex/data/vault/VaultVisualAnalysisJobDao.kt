package com.irminsul.codex.data.vault

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface VaultVisualAnalysisJobDao {
    @Query("SELECT * FROM vault_visual_analysis_jobs ORDER BY updatedAtEpochMillis DESC")
    fun observeAll(): Flow<List<VaultVisualAnalysisJobEntity>>

    @Query("SELECT * FROM vault_visual_analysis_jobs WHERE jobId = :jobId")
    suspend fun get(jobId: String): VaultVisualAnalysisJobEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: VaultVisualAnalysisJobEntity)

    @Query("DELETE FROM vault_visual_analysis_jobs WHERE jobId = :jobId")
    suspend fun delete(jobId: String)

    @Query("DELETE FROM vault_visual_analysis_jobs WHERE status IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'OUTCOME_UNKNOWN') AND updatedAtEpochMillis < :cutoffEpochMillis")
    suspend fun deleteTerminalBefore(cutoffEpochMillis: Long): Int
}
