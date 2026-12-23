package com.irminsul.codex.domain.agent

import org.junit.Assert.assertThrows
import org.junit.Test

class AgentRunTransitionTest {
    private val queued = AgentRun(
        id = "run-1",
        agentId = "agent-1",
        prompt = "Research this topic.",
        status = AgentRunStatus.QUEUED,
        createdAtEpochMillis = 100
    )

    @Test
    fun allowsQueuedRunToStartAndRunningRunToComplete() {
        val running = queued.copy(status = AgentRunStatus.RUNNING, startedAtEpochMillis = 110)
        AgentRunTransition.validate(queued, running)
        AgentRunTransition.validate(
            running,
            running.copy(
                status = AgentRunStatus.COMPLETED,
                result = "Completed.",
                finishedAtEpochMillis = 120
            )
        )
    }

    @Test
    fun allowsInterruptedQueuedOrRunningRunToFail() {
        AgentRunTransition.validate(
            queued,
            queued.copy(
                status = AgentRunStatus.FAILED,
                result = "Interrupted.",
                finishedAtEpochMillis = 110
            )
        )
        val running = queued.copy(status = AgentRunStatus.RUNNING, startedAtEpochMillis = 105)
        AgentRunTransition.validate(
            running,
            running.copy(
                status = AgentRunStatus.FAILED,
                result = "Interrupted.",
                finishedAtEpochMillis = 110
            )
        )
    }

    @Test
    fun recordsCancellationInterruptionAndLeaseExpiryAsDistinctTerminalStates() {
        val running = queued.copy(status = AgentRunStatus.RUNNING, startedAtEpochMillis = 105)
        listOf(
            AgentRunStatus.INTERRUPTED,
            AgentRunStatus.CANCELLED,
            AgentRunStatus.LEASE_EXPIRED,
            AgentRunStatus.REJECTED
        ).forEachIndexed { index, status ->
            AgentRunTransition.validate(
                running,
                running.copy(
                    status = status,
                    result = "Terminal state: ${status.name}",
                    finishedAtEpochMillis = 110L + index
                )
            )
        }
        AgentRunTransition.validate(
            queued,
            queued.copy(
                status = AgentRunStatus.INTERRUPTED,
                result = "Interrupted before execution.",
                finishedAtEpochMillis = 110
            )
        )
    }

    @Test
    fun permitsExactRetryButRejectsTerminalMutation() {
        val completed = queued.copy(
            status = AgentRunStatus.COMPLETED,
            result = "Completed.",
            startedAtEpochMillis = 105,
            finishedAtEpochMillis = 110
        )
        AgentRunTransition.validate(completed, completed)
        assertThrows(IllegalArgumentException::class.java) {
            AgentRunTransition.validate(completed, completed.copy(result = "Different result."))
        }
    }

    @Test
    fun rejectsReopeningFailedRunAndChangingPrompt() {
        val failed = queued.copy(
            status = AgentRunStatus.FAILED,
            result = "Failed.",
            finishedAtEpochMillis = 110
        )
        assertThrows(IllegalArgumentException::class.java) {
            AgentRunTransition.validate(
                failed,
                failed.copy(status = AgentRunStatus.RUNNING, result = null, finishedAtEpochMillis = null)
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            AgentRunTransition.validate(queued, queued.copy(prompt = "A different task."))
        }
    }
}
