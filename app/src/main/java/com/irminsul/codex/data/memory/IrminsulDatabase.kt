package com.irminsul.codex.data.memory

import android.content.Context
import com.irminsul.codex.data.knowledge.KnowledgeGraphDao
import com.irminsul.codex.data.knowledge.KnowledgeEntityRecord
import com.irminsul.codex.data.knowledge.KnowledgeRelationshipRecord
import com.irminsul.codex.data.project.ProjectRecord
import com.irminsul.codex.data.project.ProjectTaskRecord
import com.irminsul.codex.data.project.TaskStatusOperationReceipt
import com.irminsul.codex.data.project.TaskStatusUndoReceipt
import com.irminsul.codex.data.agent.AgentDao
import com.irminsul.codex.data.agent.AgentProfileRecord
import com.irminsul.codex.data.agent.AgentRunRecord
import com.irminsul.codex.data.agent.AgentExecutionStepRecord
import com.irminsul.codex.data.agent.AgentRunOwnershipRecord
import com.irminsul.codex.data.agent.AgentEffectReconciliationReceiptRecord
import com.irminsul.codex.data.agent.AgentSpecialistPreferenceDao
import com.irminsul.codex.data.agent.AgentSpecialistPreferenceEntity
import com.irminsul.codex.data.document.DocumentDao
import com.irminsul.codex.data.document.DocumentEntity
import com.irminsul.codex.data.vault.VaultVisualAnalysisJobDao
import com.irminsul.codex.data.vault.VaultVisualAnalysisJobEntity
import com.irminsul.codex.data.vault.VaultMathRecognitionQualificationDao
import com.irminsul.codex.data.vault.VaultMathRecognitionQualificationEntity
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        MemoryRecordEntity::class,
        MemoryRevisionEntity::class,
        AssistantConversationEntity::class,
        AssistantMessageEntity::class,
        KnowledgeEntityRecord::class,
        KnowledgeRelationshipRecord::class,
        ProjectRecord::class,
        ProjectTaskRecord::class,
        AgentProfileRecord::class,
        AgentRunRecord::class,
        AgentExecutionStepRecord::class,
        AgentRunOwnershipRecord::class,
        AgentEffectReconciliationReceiptRecord::class,
        AgentSpecialistPreferenceEntity::class,
        TaskStatusOperationReceipt::class,
        TaskStatusUndoReceipt::class,
        DocumentEntity::class,
        VaultVisualAnalysisJobEntity::class,
        VaultMathRecognitionQualificationEntity::class
    ],
    version = 18,
    exportSchema = false
)
abstract class IrminsulDatabase : RoomDatabase() {
    abstract fun memoryDao(): MemoryDao
    abstract fun assistantConversationDao(): AssistantConversationDao
    abstract fun knowledgeGraphDao(): KnowledgeGraphDao
    abstract fun projectDao(): com.irminsul.codex.data.project.ProjectDao
    abstract fun agentDao(): AgentDao
    abstract fun agentSpecialistPreferenceDao(): AgentSpecialistPreferenceDao
    abstract fun documentDao(): DocumentDao
    abstract fun vaultVisualAnalysisJobDao(): VaultVisualAnalysisJobDao
    abstract fun vaultMathRecognitionQualificationDao(): VaultMathRecognitionQualificationDao

    companion object {
        const val DATABASE_NAME = "irminsul_memory.db"

        /**
         * Adds conversation storage without touching existing encrypted memory tables.
         * Conversation payloads are encrypted before they reach Room.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS assistant_conversations (
                        id TEXT NOT NULL,
                        createdAtEpochMillis INTEGER NOT NULL,
                        updatedAtEpochMillis INTEGER NOT NULL,
                        encryptedMetadata TEXT NOT NULL,
                        PRIMARY KEY(id)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS assistant_messages (
                        id TEXT NOT NULL,
                        conversationId TEXT NOT NULL,
                        sequence INTEGER NOT NULL,
                        createdAtEpochMillis INTEGER NOT NULL,
                        encryptedPayload TEXT NOT NULL,
                        PRIMARY KEY(id),
                        FOREIGN KEY(conversationId) REFERENCES assistant_conversations(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_assistant_messages_conversationId_sequence " +
                        "ON assistant_messages(conversationId, sequence)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_assistant_messages_conversationId " +
                        "ON assistant_messages(conversationId)"
                )
            }
        }

        /** Adds the encrypted knowledge graph without rewriting existing records. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS knowledge_entities (
                        id TEXT NOT NULL,
                        updatedAtEpochMillis INTEGER NOT NULL,
                        encryptedPayload TEXT NOT NULL,
                        PRIMARY KEY(id)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS knowledge_relationships (
                        id TEXT NOT NULL,
                        fromEntityId TEXT NOT NULL,
                        toEntityId TEXT NOT NULL,
                        recordedAtEpochMillis INTEGER NOT NULL,
                        validFromEpochMillis INTEGER NOT NULL,
                        validUntilEpochMillis INTEGER,
                        encryptedPayload TEXT NOT NULL,
                        PRIMARY KEY(id),
                        FOREIGN KEY(fromEntityId) REFERENCES knowledge_entities(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(toEntityId) REFERENCES knowledge_entities(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_knowledge_relationships_fromEntityId ON knowledge_relationships(fromEntityId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_knowledge_relationships_toEntityId ON knowledge_relationships(toEntityId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_knowledge_relationships_recordedAtEpochMillis ON knowledge_relationships(recordedAtEpochMillis)")
            }
        }

        /** Adds encrypted project/task storage without rewriting existing user data. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS projects (
                        id TEXT NOT NULL,
                        createdAtEpochMillis INTEGER NOT NULL,
                        updatedAtEpochMillis INTEGER NOT NULL,
                        encryptedPayload TEXT NOT NULL,
                        PRIMARY KEY(id)
                    )
                """.trimIndent())
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS project_tasks (
                        id TEXT NOT NULL,
                        projectId TEXT NOT NULL,
                        parentTaskId TEXT,
                        createdAtEpochMillis INTEGER NOT NULL,
                        updatedAtEpochMillis INTEGER NOT NULL,
                        dueAtEpochMillis INTEGER,
                        encryptedPayload TEXT NOT NULL,
                        PRIMARY KEY(id),
                        FOREIGN KEY(projectId) REFERENCES projects(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(parentTaskId, projectId) REFERENCES project_tasks(id, projectId)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_project_tasks_projectId_updatedAtEpochMillis ON project_tasks(projectId, updatedAtEpochMillis)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_project_tasks_id_projectId ON project_tasks(id, projectId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_project_tasks_parentTaskId_projectId ON project_tasks(parentTaskId, projectId)")
            }
        }

        /** Adds encrypted agent profiles and run history without changing existing user data. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS agent_profiles (id TEXT NOT NULL, createdAtEpochMillis INTEGER NOT NULL, updatedAtEpochMillis INTEGER NOT NULL, encryptedPayload TEXT NOT NULL, PRIMARY KEY(id))")
                db.execSQL("CREATE TABLE IF NOT EXISTS agent_runs (id TEXT NOT NULL, agentId TEXT NOT NULL, status TEXT NOT NULL, createdAtEpochMillis INTEGER NOT NULL, finishedAtEpochMillis INTEGER, encryptedPayload TEXT NOT NULL, PRIMARY KEY(id), FOREIGN KEY(agentId) REFERENCES agent_profiles(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_agent_runs_agentId_createdAtEpochMillis ON agent_runs(agentId, createdAtEpochMillis)")
            }
        }

        /** Adds encrypted document records without rewriting existing local data. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS documents (
                        id TEXT NOT NULL,
                        importedAtEpochMillis INTEGER NOT NULL,
                        encryptedPayload TEXT NOT NULL,
                        PRIMARY KEY(id)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_documents_importedAtEpochMillis " +
                        "ON documents(importedAtEpochMillis)"
                )
            }
        }


        /** Adds encrypted per-tool execution checkpoints; existing run history is unchanged. */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS agent_execution_steps (
                        id TEXT NOT NULL,
                        runId TEXT NOT NULL,
                        sequence INTEGER NOT NULL,
                        toolCallId TEXT NOT NULL,
                        idempotencyKey TEXT NOT NULL,
                        status TEXT NOT NULL,
                        createdAtEpochMillis INTEGER NOT NULL,
                        updatedAtEpochMillis INTEGER NOT NULL,
                        encryptedPayload TEXT NOT NULL,
                        PRIMARY KEY(id),
                        FOREIGN KEY(runId) REFERENCES agent_runs(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_agent_execution_steps_runId_sequence ON agent_execution_steps(runId, sequence)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_agent_execution_steps_runId_toolCallId ON agent_execution_steps(runId, toolCallId)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_agent_execution_steps_idempotencyKey ON agent_execution_steps(idempotencyKey)")
            }
        }

        /** Adds atomic idempotency receipts for local task-status mutations. */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS task_status_operation_receipts (idempotencyKey TEXT NOT NULL, taskId TEXT NOT NULL, expectedUpdatedAtEpochMillis INTEGER NOT NULL, requestedStatus TEXT NOT NULL, resultingUpdatedAtEpochMillis INTEGER NOT NULL, PRIMARY KEY(idempotencyKey))")
            }
        }


        /** Stores optional specialist enablement without coupling it to registry versions. */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS agent_specialist_preferences (specialistId TEXT NOT NULL, enabled INTEGER NOT NULL, updatedAtEpochMillis INTEGER NOT NULL, PRIMARY KEY(specialistId))")
            }
        }

        /** Stores encrypted metadata for resumable visual-analysis jobs. */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS vault_visual_analysis_jobs (
                        jobId TEXT NOT NULL,
                        status TEXT NOT NULL,
                        createdAtEpochMillis INTEGER NOT NULL,
                        updatedAtEpochMillis INTEGER NOT NULL,
                        encryptedPayload TEXT NOT NULL,
                        PRIMARY KEY(jobId)
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_vault_visual_analysis_jobs_status_updatedAtEpochMillis ON vault_visual_analysis_jobs(status, updatedAtEpochMillis)")
            }
        }

        /** Adds durable receipts for conditional task-status undo. */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS task_status_undo_receipts (idempotencyKey TEXT NOT NULL, originalOperationKey TEXT NOT NULL, taskId TEXT NOT NULL, originalBeforeRevisionEpochMillis INTEGER NOT NULL, expectedPostRevision INTEGER NOT NULL, encryptedRequestFingerprint TEXT NOT NULL, resultingUpdatedAtEpochMillis INTEGER NOT NULL, PRIMARY KEY(idempotencyKey))")
            }
        }


        /** Stores encrypted, exact-model math qualification evidence without altering prior records. */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS vault_math_recognition_qualifications (
                        qualificationId TEXT NOT NULL,
                        providerId TEXT NOT NULL,
                        modelId TEXT NOT NULL,
                        profile TEXT NOT NULL,
                        evaluatedAtEpochMillis INTEGER NOT NULL,
                        expiresAtEpochMillis INTEGER NOT NULL,
                        encryptedPayload TEXT NOT NULL,
                        PRIMARY KEY(qualificationId)
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_vault_math_recognition_qualifications_providerId_modelId_profile_evaluatedAtEpochMillis ON vault_math_recognition_qualifications(providerId, modelId, profile, evaluatedAtEpochMillis)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_vault_math_recognition_qualifications_expiresAtEpochMillis ON vault_math_recognition_qualifications(expiresAtEpochMillis)")
            }
        }

        /** Adds persistent execution ownership with monotonically increasing fencing generations. */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS agent_run_ownership (
                        runId TEXT NOT NULL,
                        ownerTokenHash TEXT,
                        fencingGeneration INTEGER NOT NULL,
                        leaseExpiresAtEpochMillis INTEGER NOT NULL,
                        heartbeatAtEpochMillis INTEGER NOT NULL,
                        PRIMARY KEY(runId),
                        FOREIGN KEY(runId) REFERENCES agent_runs(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_agent_run_ownership_leaseExpiresAtEpochMillis ON agent_run_ownership(leaseExpiresAtEpochMillis)")
            }
        }

        /** Adds encrypted, call-identity-bound external effect reconciliation receipts. */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS agent_effect_reconciliation_receipts (
                        idempotencyKey TEXT NOT NULL,
                        runId TEXT NOT NULL,
                        stepId TEXT NOT NULL,
                        callId TEXT NOT NULL,
                        adapterId TEXT NOT NULL,
                        outcome TEXT NOT NULL,
                        observedAtEpochMillis INTEGER NOT NULL,
                        encryptedPayload TEXT NOT NULL,
                        PRIMARY KEY(idempotencyKey),
                        FOREIGN KEY(stepId) REFERENCES agent_execution_steps(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_agent_effect_reconciliation_receipts_stepId ON agent_effect_reconciliation_receipts(stepId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_agent_effect_reconciliation_receipts_runId_observedAtEpochMillis ON agent_effect_reconciliation_receipts(runId, observedAtEpochMillis)")
            }
        }


        /** Replaces the single receipt per call with append-only reconciliation observations. */
        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS agent_effect_reconciliation_observations (
                        observationId TEXT NOT NULL,
                        idempotencyKey TEXT NOT NULL,
                        runId TEXT NOT NULL,
                        stepId TEXT NOT NULL,
                        callId TEXT NOT NULL,
                        adapterId TEXT NOT NULL,
                        outcome TEXT NOT NULL,
                        observedAtEpochMillis INTEGER NOT NULL,
                        encryptedPayload TEXT NOT NULL,
                        PRIMARY KEY(observationId),
                        FOREIGN KEY(stepId) REFERENCES agent_execution_steps(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL("""
                    INSERT INTO agent_effect_reconciliation_observations
                        (observationId, idempotencyKey, runId, stepId, callId, adapterId,
                         outcome, observedAtEpochMillis, encryptedPayload)
                    SELECT idempotencyKey, idempotencyKey, runId, stepId, callId, adapterId,
                           outcome, observedAtEpochMillis, encryptedPayload
                    FROM agent_effect_reconciliation_receipts
                """.trimIndent())
                db.execSQL("DROP TABLE agent_effect_reconciliation_receipts")
                db.execSQL("ALTER TABLE agent_effect_reconciliation_observations RENAME TO agent_effect_reconciliation_receipts")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_agent_effect_reconciliation_receipts_idempotencyKey_observedAtEpochMillis ON agent_effect_reconciliation_receipts(idempotencyKey, observedAtEpochMillis)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_agent_effect_reconciliation_receipts_stepId ON agent_effect_reconciliation_receipts(stepId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_agent_effect_reconciliation_receipts_runId_observedAtEpochMillis ON agent_effect_reconciliation_receipts(runId, observedAtEpochMillis)")
            }
        }


        /** Adds SQL-visible adapter-version and request-fingerprint gates to receipt rows. */
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE agent_effect_reconciliation_receipts ADD COLUMN adapterVersion TEXT")
                db.execSQL("ALTER TABLE agent_effect_reconciliation_receipts ADD COLUMN requestFingerprintSha256 TEXT")
            }
        }

        /** Adds SQL-visible resource identity to checkpoints and reconciliation observations. */
        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE agent_execution_steps ADD COLUMN resourceIdentitySha256 TEXT")
                db.execSQL("ALTER TABLE agent_effect_reconciliation_receipts ADD COLUMN resourceIdentitySha256 TEXT")
            }
        }

        /** Adds exact provider and credential-generation bindings to durable execution evidence. */
        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE agent_execution_steps ADD COLUMN providerConfigurationFingerprintSha256 TEXT")
                db.execSQL("ALTER TABLE agent_execution_steps ADD COLUMN credentialGenerationReference TEXT")
                db.execSQL("ALTER TABLE agent_effect_reconciliation_receipts ADD COLUMN providerConfigurationFingerprintSha256 TEXT")
                db.execSQL("ALTER TABLE agent_effect_reconciliation_receipts ADD COLUMN credentialGenerationReference TEXT")
            }
        }

        fun create(context: Context): IrminsulDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                IrminsulDatabase::class.java,
                DATABASE_NAME
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18)
                .build()
    }
}
