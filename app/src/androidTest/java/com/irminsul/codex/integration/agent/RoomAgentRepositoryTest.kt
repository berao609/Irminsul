package com.irminsul.codex.integration.agent

import android.content.Context
import android.security.keystore.KeyPermanentlyInvalidatedException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.irminsul.codex.data.memory.IrminsulDatabase
import com.irminsul.codex.domain.agent.AgentProfile
import com.irminsul.codex.domain.agent.AgentRun
import com.irminsul.codex.domain.agent.AgentRunStatus
import com.irminsul.codex.integration.security.AgentCipher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.security.GeneralSecurityException

class RoomAgentRepositoryTest {
    private lateinit var database: IrminsulDatabase
    private lateinit var repository: RoomAgentRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, IrminsulDatabase::class.java).build()
        repository = RoomAgentRepository(database.agentDao(), AgentCipher(context))
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun profileAndRunRoundTripWithoutPlaintextAtRest() = runBlocking {
        val agent = agent()
        repository.createAgent(agent)
        val run = completedRun()
        repository.createRun(run)

        val profileRow = database.agentDao().getAgent(agent.id)!!
        val runRow = database.agentDao().getRun(run.id)!!
        assertFalse(profileRow.encryptedPayload.contains(agent.name))
        assertFalse(profileRow.encryptedPayload.contains(agent.instructions))
        assertFalse(runRow.encryptedPayload.contains(run.prompt))
        assertFalse(runRow.encryptedPayload.contains(run.result!!))
        assertEquals(agent, repository.getAgent(agent.id))
        assertEquals(run, repository.listRuns(agent.id).single())
    }

    @Test
    fun deletingAgentCascadesItsRunHistory() = runBlocking {
        val agent = agent()
        repository.createAgent(agent)
        repository.createRun(completedRun())

        repository.deleteAgent(agent.id)

        assertNull(repository.getAgent(agent.id))
        assertEquals(emptyList<AgentRun>(), repository.listRuns())
    }

    @Test
    fun indexedRunStatusTamperingIsRejectedByAuthenticatedPayload() = runBlocking {
        val agent = agent()
        repository.createAgent(agent)
        val run = completedRun()
        repository.createRun(run)
        val row = database.agentDao().getRun(run.id)!!
        database.agentDao().updateRun(row.copy(status = AgentRunStatus.FAILED.name))

        assertThrows(GeneralSecurityException::class.java) {
            runBlocking { repository.listRuns(agent.id) }
        }
    }

    private fun agent() = AgentProfile(
        id = "agent-1",
        name = "Private research agent",
        role = "Research analyst",
        instructions = "Use private operating instructions.",
        createdAtEpochMillis = 100,
        updatedAtEpochMillis = 100
    )

    private fun completedRun() = AgentRun(
        id = "run-1",
        agentId = "agent-1",
        prompt = "A private task prompt.",
        status = AgentRunStatus.COMPLETED,
        result = "A private result.",
        createdAtEpochMillis = 200,
        startedAtEpochMillis = 201,
        finishedAtEpochMillis = 202
    )
}
