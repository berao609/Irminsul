package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.model.StructuredData
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantToolRuntimeTest {
    private val completedAt = Instant.parse("2026-12-01T12:00:00Z")
    private val clock = Clock.fixed(completedAt, ZoneOffset.UTC)

    @Test
    fun dispatchExecutesRegisteredReversibleToolAndReturnsTrace() {
        var executions = 0
        val dispatcher = dispatcher(handler = object : TestHandler() {
            override fun execute(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome {
                executions++
                return AssistantToolExecutionOutcome.Success(
                    "Selection updated.",
                    objectValue("selectedId" to number("12"))
                )
            }
        })

        val result = dispatcher.dispatch(call(), allowedPolicy())

        assertEquals(AssistantToolDispatchStatus.SUCCESS, result.status)
        assertEquals(1, executions)
        assertEquals("Selection updated.", result.message)
        assertEquals("call-1", result.trace.callId)
        assertEquals("test.select", result.trace.toolId)
        assertEquals(completedAt, result.trace.completedAt)
        assertEquals(number("12"), result.output?.fields?.get("selectedId"))
    }

    @Test
    fun dispatchRejectsUnknownTool() {
        val result = dispatcher().dispatch(
            call(toolId = "missing.tool"),
            allowedPolicy()
        )

        assertEquals(AssistantToolDispatchStatus.UNKNOWN_TOOL, result.status)
    }

    @Test
    fun dispatchRejectsMissingRequiredArgument() {
        val result = dispatcher().dispatch(
            call(arguments = objectValue()),
            allowedPolicy()
        )

        assertEquals(AssistantToolDispatchStatus.INVALID_ARGUMENTS, result.status)
        assertTrue(result.message.contains("required", ignoreCase = true))
    }

    @Test
    fun dispatchRejectsUnknownArgumentAndWrongType() {
        val unknown = dispatcher().dispatch(
            call(arguments = objectValue(
                "selectionId" to number("7"),
                "unexpected" to string("x")
            )),
            allowedPolicy()
        )
        val wrongType = dispatcher().dispatch(
            call(arguments = objectValue("selectionId" to string("7"))),
            allowedPolicy()
        )

        assertEquals(AssistantToolDispatchStatus.INVALID_ARGUMENTS, unknown.status)
        assertEquals(AssistantToolDispatchStatus.INVALID_ARGUMENTS, wrongType.status)
    }

    @Test
    fun dispatchRejectsUnschematizedNestedArguments() {
        val result = dispatcher().dispatch(
            call(arguments = objectValue(
                "selectionId" to number("7"),
                "nested" to objectValue("unvalidated" to string("value"))
            )),
            allowedPolicy()
        )

        assertEquals(AssistantToolDispatchStatus.INVALID_ARGUMENTS, result.status)
        assertTrue(result.message.contains("Unknown argument"))
    }

    @Test
    fun dispatchRejectsNumericArgumentsOutsideDeclaredBounds() {
        val result = dispatcher().dispatch(
            call(arguments = objectValue("selectionId" to number("101"))),
            allowedPolicy()
        )

        assertEquals(AssistantToolDispatchStatus.INVALID_ARGUMENTS, result.status)
        assertTrue(result.message.contains("maximum"))
    }

    @Test
    fun dispatchRequiresSeparateActionPermission() {
        var executions = 0
        val result = dispatcher(handler = object : TestHandler() {
            override fun execute(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome {
                executions++
                return AssistantToolExecutionOutcome.Success("done")
            }
        }).dispatch(call(), AssistantToolExecutionPolicy(canExecuteActions = false))

        assertEquals(AssistantToolDispatchStatus.PERMISSION_DENIED, result.status)
        assertEquals(0, executions)
    }

    @Test
    fun consequentialActionReturnsConfirmationPreviewWithoutExecuting() {
        var executions = 0
        val result = dispatcher(
            risk = AssistantToolRisk.CONSEQUENTIAL,
            handler = object : TestHandler() {
                override fun confirmationSummary(arguments: StructuredData.ObjectValue) =
                    "Change the selected character to ID 7."

                override fun execute(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome {
                    executions++
                    return AssistantToolExecutionOutcome.Success("changed")
                }
            }
        ).dispatch(call(), allowedPolicy())

        assertEquals(AssistantToolDispatchStatus.CONFIRMATION_REQUIRED, result.status)
        assertEquals("Change the selected character to ID 7.", result.confirmationSummary)
        assertEquals(0, executions)
    }

    @Test
    fun consequentialToolWithoutSpecificPreviewFailsClosed() {
        var executions = 0
        val result = dispatcher(
            risk = AssistantToolRisk.CONSEQUENTIAL,
            handler = object : TestHandler() {
                override fun execute(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome {
                    executions++
                    return AssistantToolExecutionOutcome.Success("changed")
                }
            }
        ).dispatch(call(), allowedPolicy())

        assertEquals(AssistantToolDispatchStatus.INVALID_TOOL_CONFIGURATION, result.status)
        assertEquals(0, executions)
        assertNull(result.confirmationSummary)
    }

    @Test
    fun approvedConfirmationExecutesOnlyTheMatchingCallAndRevalidatesState() {
        var validations = 0
        var executions = 0
        val toolCall = call()
        val result = dispatcher(
            risk = AssistantToolRisk.PERSISTENT,
            handler = object : TestHandler() {
                override fun validateCurrentState(arguments: StructuredData.ObjectValue): AssistantToolStateValidation {
                    validations++
                    return AssistantToolStateValidation.Valid
                }

                override fun execute(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome {
                    executions++
                    return AssistantToolExecutionOutcome.Success("saved")
                }
            }
        ).dispatch(
            toolCall,
            allowedPolicy(),
            AssistantToolConfirmation.Approved(toolCall.callId, toolCall.arguments)
        )

        assertEquals(AssistantToolDispatchStatus.SUCCESS, result.status)
        assertEquals(2, validations)
        assertEquals(1, executions)
    }

    @Test
    fun deniedConfirmationNeverExecutes() {
        var executions = 0
        val toolCall = call()
        val result = dispatcher(risk = AssistantToolRisk.DESTRUCTIVE, handler = object : TestHandler() {
            override fun execute(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome {
                executions++
                return AssistantToolExecutionOutcome.Success("deleted")
            }
        }).dispatch(
            toolCall,
            allowedPolicy(),
            AssistantToolConfirmation.Denied(toolCall.callId, toolCall.arguments)
        )

        assertEquals(AssistantToolDispatchStatus.CONFIRMATION_DENIED, result.status)
        assertEquals(0, executions)
    }

    @Test
    fun confirmationCannotBeReusedForDifferentArgumentsOrCallId() {
        val original = call()
        val changedArguments = original.copy(
            arguments = objectValue("selectionId" to number("8"))
        )
        val result = dispatcher(risk = AssistantToolRisk.CONSEQUENTIAL).dispatch(
            changedArguments,
            allowedPolicy(),
            AssistantToolConfirmation.Approved(original.callId, original.arguments)
        )

        assertEquals(AssistantToolDispatchStatus.CONFIRMATION_MISMATCH, result.status)
    }

    @Test
    fun staleCurrentStateBlocksExecutionEvenAfterConfirmation() {
        var validations = 0
        var executions = 0
        val toolCall = call()
        val result = dispatcher(
            risk = AssistantToolRisk.CONSEQUENTIAL,
            handler = object : TestHandler() {
                override fun validateCurrentState(arguments: StructuredData.ObjectValue): AssistantToolStateValidation {
                    validations++
                    return if (validations == 1) {
                        AssistantToolStateValidation.Valid
                    } else {
                        AssistantToolStateValidation.Stale("The selected account changed.")
                    }
                }

                override fun execute(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome {
                    executions++
                    return AssistantToolExecutionOutcome.Success("changed")
                }
            }
        ).dispatch(
            toolCall,
            allowedPolicy(),
            AssistantToolConfirmation.Approved(toolCall.callId, toolCall.arguments)
        )

        assertEquals(AssistantToolDispatchStatus.STALE_CURRENT_STATE, result.status)
        assertEquals(0, executions)
    }

    @Test
    fun invalidCurrentStateBlocksExecution() {
        var executions = 0
        val result = dispatcher(handler = object : TestHandler() {
            override fun validateCurrentState(arguments: StructuredData.ObjectValue) =
                AssistantToolStateValidation.Invalid("The requested target is not selectable.")

            override fun execute(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome {
                executions++
                return AssistantToolExecutionOutcome.Success("done")
            }
        }).dispatch(call(), allowedPolicy())

        assertEquals(AssistantToolDispatchStatus.INVALID_CURRENT_STATE, result.status)
        assertEquals(0, executions)
    }

    @Test
    fun handlerFailureIsReturnedAsExecutionFailure() {
        val result = dispatcher(handler = object : TestHandler() {
            override fun execute(arguments: StructuredData.ObjectValue) =
                AssistantToolExecutionOutcome.Failure("The domain operation was rejected.")
        }).dispatch(call(), allowedPolicy())

        assertEquals(AssistantToolDispatchStatus.EXECUTION_FAILED, result.status)
        assertEquals("The domain operation was rejected.", result.message)
        assertNotNull(result.trace)
    }

    @Test
    fun unexpectedHandlerExceptionIsSanitized() {
        val result = dispatcher(handler = object : TestHandler() {
            override fun execute(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome {
                throw IllegalStateException("provider key must not be exposed")
            }
        }).dispatch(call(), allowedPolicy())

        assertEquals(AssistantToolDispatchStatus.EXECUTION_FAILED, result.status)
        assertEquals("The action failed unexpectedly.", result.message)
        assertFalse(result.message.contains("provider key"))
    }

    @Test
    fun cancellationIsPropagatedInsteadOfConvertedToFailure() {
        var propagated = false
        try {
            dispatcher(handler = object : TestHandler() {
                override fun execute(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome {
                    throw java.util.concurrent.CancellationException("cancel")
                }
            }).dispatch(call(), allowedPolicy())
        } catch (_: java.util.concurrent.CancellationException) {
            propagated = true
        }

        assertTrue(propagated)
    }

    @Test
    fun duplicateToolIdsAreRejectedAtRegistryConstruction() {
        val registration = registration()
        expectIllegalArgument {
            AssistantToolRegistry(listOf(registration, registration))
        }
    }

    @Test
    fun registryDefinitionsAreSortedAndExposeNoHandlerDetails() {
        val first = registration(id = "test.zed")
        val second = registration(id = "test.alpha")
        val registry = AssistantToolRegistry(listOf(first, second))

        assertEquals(listOf("test.alpha", "test.zed"), registry.definitions().map { it.id })
        assertNull(registry.find("not.registered"))
        assertFalse(registry.definitions().any { it.description.contains("handler", ignoreCase = true) })
    }

    private abstract class TestHandler : AssistantToolHandler {
        override fun validateCurrentState(
            arguments: StructuredData.ObjectValue
        ): AssistantToolStateValidation = AssistantToolStateValidation.Valid
    }

    private fun dispatcher(
        risk: AssistantToolRisk = AssistantToolRisk.REVERSIBLE,
        handler: AssistantToolHandler = successfulHandler()
    ) = AssistantToolDispatcher(
        AssistantToolRegistry(listOf(registration(risk = risk, handler = handler))),
        clock
    )

    private fun registration(
        id: String = "test.select",
        risk: AssistantToolRisk = AssistantToolRisk.REVERSIBLE,
        handler: AssistantToolHandler = successfulHandler()
    ) = AssistantToolRegistration(
        definition = AssistantToolDefinition(
            id = id,
            description = "Select a supported item.",
            parameters = listOf(
                AssistantToolParameter(
                    name = "selectionId",
                    type = AssistantToolValueType.INTEGER,
                    minimum = "1",
                    maximum = "100"
                )
            ),
            risk = risk
        ),
        handler = handler
    )

    private fun successfulHandler() = object : TestHandler() {
        override fun execute(arguments: StructuredData.ObjectValue) =
            AssistantToolExecutionOutcome.Success("done")
    }

    private fun call(
        toolId: String = "test.select",
        arguments: StructuredData.ObjectValue = objectValue("selectionId" to number("7"))
    ) = AssistantToolCall("call-1", toolId, arguments)

    private fun allowedPolicy() = AssistantToolExecutionPolicy(canExecuteActions = true)

    private fun objectValue(vararg fields: Pair<String, StructuredData>) =
        StructuredData.ObjectValue(fields.toMap())

    private fun string(value: String) = StructuredData.StringValue(value)
    private fun number(value: String) = StructuredData.NumberValue(value)

    private fun expectIllegalArgument(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected IllegalArgumentException.")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }
}
