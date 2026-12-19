package com.irminsul.codex.domain.agent

import org.junit.Assert.assertThrows
import org.junit.Test

class AgentExecutionStepTransitionTest {
    private val prepared = AgentExecutionStep(
        id = "step-1",
        runId = "run-1",
        sequence = 0,
        toolCallId = "call-1",
        idempotencyKey = "run-1:0:call-1",
        toolName = "vault.note.update",
        argumentsJson = """{"path":"notes/a.md","content":"approved content"}""",
        status = AgentExecutionStepStatus.PREPARED,
        createdAtEpochMillis = 100,
        updatedAtEpochMillis = 100
    )

    @Test
    fun allowsApprovalAndSuccessfulExecutionPath() {
        val waiting = prepared.copy(status = AgentExecutionStepStatus.AWAITING_APPROVAL)
        AgentExecutionStepTransition.validate(prepared, waiting)
        val approved = waiting.copy(status = AgentExecutionStepStatus.APPROVED)
        AgentExecutionStepTransition.validate(waiting, approved)
        val executing = approved.copy(status = AgentExecutionStepStatus.EXECUTING)
        AgentExecutionStepTransition.validate(approved, executing)
        AgentExecutionStepTransition.validate(
            executing,
            executing.copy(
                status = AgentExecutionStepStatus.SUCCEEDED,
                resultJson = """{"revision":"abc"}"""
            )
        )
    }

    @Test
    fun permitsUnknownOutcomeButNeverAutomaticReplay() {
        val approved = prepared.copy(status = AgentExecutionStepStatus.APPROVED)
        val executing = approved.copy(status = AgentExecutionStepStatus.EXECUTING)
        AgentExecutionStepTransition.validate(approved, executing)
        val unknown = executing.copy(status = AgentExecutionStepStatus.OUTCOME_UNKNOWN)
        AgentExecutionStepTransition.validate(executing, unknown)
        assertThrows(IllegalArgumentException::class.java) {
            AgentExecutionStepTransition.validate(
                unknown,
                unknown.copy(status = AgentExecutionStepStatus.EXECUTING)
            )
        }
    }

    @Test
    fun rejectsChangesToCallIdentityOrArguments() {
        val approved = prepared.copy(status = AgentExecutionStepStatus.APPROVED)
        assertThrows(IllegalArgumentException::class.java) {
            AgentExecutionStepTransition.validate(approved, approved.copy(argumentsJson = "{}"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            AgentExecutionStepTransition.validate(approved, approved.copy(idempotencyKey = "other-key"))
        }
    }

    @Test
    fun terminalStatesCannotBeChanged() {
        val cancelled = prepared.copy(status = AgentExecutionStepStatus.CANCELLED)
        assertThrows(IllegalArgumentException::class.java) {
            AgentExecutionStepTransition.validate(
                cancelled,
                cancelled.copy(status = AgentExecutionStepStatus.APPROVED)
            )
        }
    }
    @Test
    fun recordsBeforeImageOnlyDuringExecutionAndKeepsItImmutable() {
        val executing = prepared.copy(status = AgentExecutionStepStatus.EXECUTING, updatedAtEpochMillis = 101)
        val recorded = executing.copy(
            mutationBeforeImageJson = """{"status":"OPEN","updated_at_epoch_ms":100}""",
            updatedAtEpochMillis = 102
        )
        AgentExecutionStepTransition.validate(executing, recorded)
        AgentExecutionStepTransition.validate(
            recorded,
            recorded.copy(status = AgentExecutionStepStatus.SUCCEEDED, updatedAtEpochMillis = 103)
        )
        assertThrows(IllegalArgumentException::class.java) {
            AgentExecutionStepTransition.validate(
                recorded,
                recorded.copy(mutationBeforeImageJson = """{"status":"DONE"}""", updatedAtEpochMillis = 104)
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            AgentExecutionStepTransition.validate(
                prepared,
                prepared.copy(mutationBeforeImageJson = """{"status":"OPEN"}""")
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            AgentExecutionStepTransition.validate(
                executing,
                executing.copy(updatedAtEpochMillis = 102)
            )
        }
    }
}
