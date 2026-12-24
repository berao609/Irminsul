package com.irminsul.codex.integration.assistant

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.irminsul.codex.data.memory.IrminsulDatabase
import com.irminsul.codex.domain.assistant.StoredAssistantMessage
import com.irminsul.codex.domain.assistant.StoredAssistantMessageRole
import com.irminsul.codex.domain.assistant.StoredAssistantMessageState
import com.irminsul.codex.integration.security.AssistantConversationCipher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import java.util.UUID

class RoomAssistantConversationRepositoryTest {
    private lateinit var database: IrminsulDatabase
    private lateinit var repository: RoomAssistantConversationRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, IrminsulDatabase::class.java).build()
        repository = RoomAssistantConversationRepository(
            database.assistantConversationDao(),
            AssistantConversationCipher(context)
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun conversationAndMessagesAreEncryptedAndPreserveOrderAndState() = runBlocking {
        val conversation = repository.create("A private conversation title", 100L)
        val userMessage = StoredAssistantMessage(
            id = UUID.randomUUID().toString(),
            role = StoredAssistantMessageRole.USER,
            text = "A private user message",
            createdAtEpochMillis = 110L,
            state = StoredAssistantMessageState.PENDING
        )
        repository.append(conversation.id, userMessage)
        repository.updateMessageState(
            conversation.id,
            userMessage.id,
            StoredAssistantMessageState.COMPLETE,
            120L
        )
        repository.append(
            conversation.id,
            StoredAssistantMessage(
                id = UUID.randomUUID().toString(),
                role = StoredAssistantMessageRole.ASSISTANT,
                text = "A private assistant response",
                createdAtEpochMillis = 130L,
                state = StoredAssistantMessageState.COMPLETE
            )
        )

        val rawConversation = database.assistantConversationDao().getConversation(conversation.id)
        val rawMessages = database.assistantConversationDao().getMessages(conversation.id)
        assertFalse(rawConversation!!.encryptedMetadata.contains("A private conversation title"))
        assertFalse(rawMessages.any { it.encryptedPayload.contains("A private") })

        val restored = repository.get(conversation.id)
        assertNotNull(restored)
        assertEquals("A private conversation title", restored!!.conversation.title)
        assertEquals(2, restored.conversation.messageCount)
        assertEquals("A private user message", restored.messages[0].text)
        assertEquals(StoredAssistantMessageState.COMPLETE, restored.messages[0].state)
        assertEquals(StoredAssistantMessageRole.ASSISTANT, restored.messages[1].role)
        assertEquals("A private assistant response", restored.messages[1].text)
        assertEquals(conversation.id, repository.list().single().id)
    }


    @Test
    fun completingTurnAtomicallyUpdatesUserAndAppendsAssistantResponse() = runBlocking {
        val conversation = repository.create("Atomic turn", 100L)
        val user = StoredAssistantMessage(
            id = UUID.randomUUID().toString(),
            role = StoredAssistantMessageRole.USER,
            text = "A pending request",
            createdAtEpochMillis = 110L,
            state = StoredAssistantMessageState.PENDING
        )
        repository.append(conversation.id, user)

        val completed = repository.completeTurn(
            conversation.id,
            user.id,
            StoredAssistantMessage(
                id = UUID.randomUUID().toString(),
                role = StoredAssistantMessageRole.ASSISTANT,
                text = "A persisted response",
                createdAtEpochMillis = 120L,
                state = StoredAssistantMessageState.COMPLETE
            )
        )

        assertEquals(2, completed.messages.size)
        assertEquals(StoredAssistantMessageState.COMPLETE, completed.messages[0].state)
        assertEquals("A persisted response", completed.messages[1].text)
        assertEquals(2, completed.conversation.messageCount)
    }

    @Test
    fun finishTurnAtomicallyPersistsToolActivityAndAssistantReply() = runBlocking {
        val conversation = repository.create("Tool activity", 100L)
        val user = StoredAssistantMessage(
            id = UUID.randomUUID().toString(),
            role = StoredAssistantMessageRole.USER,
            text = "Find my decision",
            createdAtEpochMillis = 110L,
            state = StoredAssistantMessageState.PENDING
        )
        repository.append(conversation.id, user)

        val finished = repository.finishTurn(
            conversationId = conversation.id,
            userMessageId = user.id,
            terminalMessages = listOf(
                StoredAssistantMessage(
                    id = UUID.randomUUID().toString(),
                    role = StoredAssistantMessageRole.TOOL_ACTIVITY,
                    text = "memory.search · success: Found 2 matching records.",
                    createdAtEpochMillis = 120L,
                    state = StoredAssistantMessageState.COMPLETE
                ),
                StoredAssistantMessage(
                    id = UUID.randomUUID().toString(),
                    role = StoredAssistantMessageRole.ASSISTANT,
                    text = "The decision was to keep the local-first design.",
                    createdAtEpochMillis = 120L,
                    state = StoredAssistantMessageState.COMPLETE
                )
            ),
            userMessageState = StoredAssistantMessageState.COMPLETE,
            finishedAtEpochMillis = 120L
        )

        assertEquals(3, finished.messages.size)
        assertEquals(StoredAssistantMessageState.COMPLETE, finished.messages[0].state)
        assertEquals(StoredAssistantMessageRole.TOOL_ACTIVITY, finished.messages[1].role)
        assertEquals("memory.search · success: Found 2 matching records.", finished.messages[1].text)
        assertEquals(StoredAssistantMessageRole.ASSISTANT, finished.messages[2].role)
        val rawMessages = database.assistantConversationDao().getMessages(conversation.id)
        assertFalse(rawMessages.any { it.encryptedPayload.contains("Found 2 matching records") })
    }

    @Test
    fun failedTurnAtomicallyKeepsToolActivityAndMarksUserMessageFailed() = runBlocking {
        val conversation = repository.create("Failed tool turn", 100L)
        val user = StoredAssistantMessage(
            id = UUID.randomUUID().toString(),
            role = StoredAssistantMessageRole.USER,
            text = "Search my local notes",
            createdAtEpochMillis = 110L,
            state = StoredAssistantMessageState.PENDING
        )
        repository.append(conversation.id, user)

        val finished = repository.finishTurn(
            conversationId = conversation.id,
            userMessageId = user.id,
            terminalMessages = listOf(
                StoredAssistantMessage(
                    id = UUID.randomUUID().toString(),
                    role = StoredAssistantMessageRole.TOOL_ACTIVITY,
                    text = "memory.search · success: Found 2 matching records.",
                    createdAtEpochMillis = 120L,
                    state = StoredAssistantMessageState.COMPLETE
                )
            ),
            userMessageState = StoredAssistantMessageState.FAILED,
            finishedAtEpochMillis = 120L
        )

        assertEquals(2, finished.messages.size)
        assertEquals(StoredAssistantMessageState.FAILED, finished.messages[0].state)
        assertEquals(StoredAssistantMessageRole.TOOL_ACTIVITY, finished.messages[1].role)
        assertEquals("memory.search · success: Found 2 matching records.", finished.messages[1].text)
    }

    @Test
    fun recentMessagesDecryptOnlyBoundedPageAndExcludeToolAndIncompleteRows() = runBlocking {
        val conversation = repository.create("Private retrieval title", 100L)
        val messages = listOf(
            StoredAssistantMessage("user-complete", StoredAssistantMessageRole.USER,
                "A completed private user decision", 110L, StoredAssistantMessageState.COMPLETE),
            StoredAssistantMessage("assistant-complete", StoredAssistantMessageRole.ASSISTANT,
                "A completed assistant explanation", 120L, StoredAssistantMessageState.COMPLETE),
            StoredAssistantMessage("tool-activity", StoredAssistantMessageRole.TOOL_ACTIVITY,
                "A private tool result", 130L, StoredAssistantMessageState.COMPLETE),
            StoredAssistantMessage("pending-user", StoredAssistantMessageRole.USER,
                "An interrupted pending request", 140L, StoredAssistantMessageState.PENDING),
            StoredAssistantMessage("failed-user", StoredAssistantMessageRole.USER,
                "A failed request", 150L, StoredAssistantMessageState.FAILED)
        )
        messages.forEach { repository.append(conversation.id, it) }

        val results = repository.recentMessages(5)

        assertEquals(2, results.size)
        assertEquals(listOf("assistant-complete", "user-complete"), results.map { it.message.id })
        assertTrue(results.all { it.conversationTitle == "Private retrieval title" })
        assertTrue(results.all { it.conversationId == conversation.id })
        assertFalse(results.any { it.message.role == StoredAssistantMessageRole.TOOL_ACTIVITY })
        assertFalse(results.any { it.message.state != StoredAssistantMessageState.COMPLETE })
        try {
            repository.recentMessages(RoomAssistantConversationRepository.MAX_RETRIEVAL_SCAN_LIMIT + 1)
            throw AssertionError("Expected retrieval scan limit validation")
        } catch (_: IllegalArgumentException) {
            // The repository rejects requests that would exceed its bounded decryption window.
        }
    }

    @Test
    fun semanticIndexSnapshotPagesAllCompletedUserAndAssistantMessages() = runBlocking {
        val conversation = repository.create("Paged semantic history", 100L)
        val expected = (0 until 235).map { index ->
            StoredAssistantMessage(
                id = "semantic-message-$index",
                role = if (index % 2 == 0) StoredAssistantMessageRole.USER else StoredAssistantMessageRole.ASSISTANT,
                text = "Completed semantic history message $index",
                createdAtEpochMillis = 1_000L + index,
                state = StoredAssistantMessageState.COMPLETE
            )
        }
        expected.forEach { repository.append(conversation.id, it) }
        repository.append(
            conversation.id,
            StoredAssistantMessage(
                "semantic-tool-excluded",
                StoredAssistantMessageRole.TOOL_ACTIVITY,
                "Tool activity must not be indexed",
                2_000L,
                StoredAssistantMessageState.COMPLETE
            )
        )
        repository.append(
            conversation.id,
            StoredAssistantMessage(
                "semantic-pending-excluded",
                StoredAssistantMessageRole.USER,
                "Pending message must not be indexed",
                2_001L,
                StoredAssistantMessageState.PENDING
            )
        )

        val actual = repository.allMessagesForSemanticIndex(pageSize = 37)

        assertEquals(expected.map { it.id }.toSet(), actual.map { it.message.id }.toSet())
        assertEquals(235, actual.size)
        assertTrue(actual.all { it.conversationTitle == "Paged semantic history" })
    }

    @Test
    fun exactMessageLookupDecryptsOnlyCompletedUserOrAssistantMessages() = runBlocking {
        val conversation = repository.create("Exact lookup", 100L)
        val completed = StoredAssistantMessage(
            "exact-completed",
            StoredAssistantMessageRole.USER,
            "A linked user decision",
            110L,
            StoredAssistantMessageState.COMPLETE
        )
        val tool = StoredAssistantMessage(
            "exact-tool",
            StoredAssistantMessageRole.TOOL_ACTIVITY,
            "A tool activity record",
            120L,
            StoredAssistantMessageState.COMPLETE
        )
        val pending = StoredAssistantMessage(
            "exact-pending",
            StoredAssistantMessageRole.USER,
            "An unfinished message",
            130L,
            StoredAssistantMessageState.PENDING
        )
        repository.append(conversation.id, completed)
        repository.append(conversation.id, tool)
        repository.append(conversation.id, pending)

        val found = repository.findMessage(completed.id)

        assertNotNull(found)
        assertEquals(conversation.id, found!!.conversationId)
        assertEquals("A linked user decision", found.message.text)
        assertEquals(null, repository.findMessage(tool.id))
        assertEquals(null, repository.findMessage(pending.id))
        assertEquals(null, repository.findMessage("missing-message"))
    }

    @Test
    fun deletingConversationCascadesOnlyItsMessages() = runBlocking {
        val first = repository.create("First conversation", 100L)
        val second = repository.create("Second conversation", 200L)
        repository.append(
            first.id,
            StoredAssistantMessage(
                UUID.randomUUID().toString(),
                StoredAssistantMessageRole.USER,
                "First private message",
                110L,
                StoredAssistantMessageState.COMPLETE
            )
        )
        repository.append(
            second.id,
            StoredAssistantMessage(
                UUID.randomUUID().toString(),
                StoredAssistantMessageRole.USER,
                "Second private message",
                210L,
                StoredAssistantMessageState.COMPLETE
            )
        )

        repository.delete(first.id)

        assertEquals(null, repository.get(first.id))
        assertEquals("Second private message", repository.get(second.id)!!.messages.single().text)
        assertEquals(listOf(second.id), repository.list().map { it.id })
    }


    @Test
    fun schemaMigrationPreservesExistingEncryptedMemoryRows() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "assistant-migration-${UUID.randomUUID()}.db"
        context.deleteDatabase(name)
        val legacy = context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null)
        try {
            legacy.execSQL(
                "CREATE TABLE IF NOT EXISTS memory_records (id TEXT NOT NULL, updatedAtEpochMillis INTEGER NOT NULL, encryptedPayload TEXT NOT NULL, PRIMARY KEY(id))"
            )
            legacy.execSQL(
                "CREATE TABLE IF NOT EXISTS memory_revisions (recordId TEXT NOT NULL, revision INTEGER NOT NULL, encryptedPayload TEXT NOT NULL, PRIMARY KEY(recordId, revision), FOREIGN KEY(recordId) REFERENCES memory_records(id) ON UPDATE NO ACTION ON DELETE CASCADE)"
            )
            legacy.execSQL("CREATE INDEX IF NOT EXISTS index_memory_revisions_recordId ON memory_revisions(recordId)")
            legacy.execSQL(
                "INSERT INTO memory_records (id, updatedAtEpochMillis, encryptedPayload) VALUES ('preserved', 100, 'opaque-encrypted-payload')"
            )
            legacy.version = 1
        } finally {
            legacy.close()
        }

        val migrated = Room.databaseBuilder(context, IrminsulDatabase::class.java, name)
            .addMigrations(
                IrminsulDatabase.MIGRATION_1_2,
                IrminsulDatabase.MIGRATION_2_3,
                IrminsulDatabase.MIGRATION_3_4,
                IrminsulDatabase.MIGRATION_4_5,
                IrminsulDatabase.MIGRATION_5_6,
                IrminsulDatabase.MIGRATION_6_7,
                IrminsulDatabase.MIGRATION_7_8,
                IrminsulDatabase.MIGRATION_8_9,
                IrminsulDatabase.MIGRATION_9_10,
                IrminsulDatabase.MIGRATION_10_11,
                IrminsulDatabase.MIGRATION_11_12,
                IrminsulDatabase.MIGRATION_12_13,
                IrminsulDatabase.MIGRATION_13_14,
                IrminsulDatabase.MIGRATION_14_15,
                IrminsulDatabase.MIGRATION_15_16,
                IrminsulDatabase.MIGRATION_16_17,
                IrminsulDatabase.MIGRATION_17_18
            )
            .build()
        try {
            val db = migrated.openHelper.writableDatabase
            db.query("SELECT encryptedPayload FROM memory_records WHERE id = 'preserved'").use { cursor ->
                assertEquals(true, cursor.moveToFirst())
                assertEquals("opaque-encrypted-payload", cursor.getString(0))
            }
            db.query("SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'assistant_messages'").use { cursor ->
                assertEquals(true, cursor.moveToFirst())
            }
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun fileBackedConversationSurvivesDatabaseReopen() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "assistant-conversation-${UUID.randomUUID()}.db"
        var fileDatabase = Room.databaseBuilder(context, IrminsulDatabase::class.java, name).build()
        try {
            val fileRepository = RoomAssistantConversationRepository(
                fileDatabase.assistantConversationDao(),
                AssistantConversationCipher(context)
            )
            val created = fileRepository.create("Persisted title", 100L)
            fileRepository.append(
                created.id,
                StoredAssistantMessage(
                    UUID.randomUUID().toString(),
                    StoredAssistantMessageRole.USER,
                    "Persisted body",
                    110L,
                    StoredAssistantMessageState.COMPLETE
                )
            )
            fileDatabase.close()

            fileDatabase = Room.databaseBuilder(context, IrminsulDatabase::class.java, name).build()
            val reopened = RoomAssistantConversationRepository(
                fileDatabase.assistantConversationDao(),
                AssistantConversationCipher(context)
            )
            assertEquals("Persisted body", reopened.get(created.id)!!.messages.single().text)
        } finally {
            fileDatabase.close()
            context.deleteDatabase(name)
        }
    }
}
