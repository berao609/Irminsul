package com.irminsul.codex.integration.assistant

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantProviderDispatchGateTest {
    @Test
    fun revocationThatWinsGatePreventsDispatchAdmission() = runBlocking {
        val mutationEntered = CompletableDeferred<Unit>()
        val releaseMutation = CompletableDeferred<Unit>()
        val authorizationChecked = CompletableDeferred<Unit>()
        val enqueued = CompletableDeferred<Unit>()

        val mutation = launch {
            AssistantProviderDispatchGate.withMutationLock {
                mutationEntered.complete(Unit)
                releaseMutation.await()
            }
        }
        mutationEntered.await()

        val dispatch = async {
            AssistantProviderDispatchGate.dispatchIfAuthorized(
                authorize = {
                    authorizationChecked.complete(Unit)
                    false
                },
                enqueue = { enqueued.complete(Unit) }
            )
        }
        yield()
        assertFalse("authorization must wait behind the mutation", authorizationChecked.isCompleted)
        releaseMutation.complete(Unit)
        mutation.join()

        assertFalse(dispatch.await())
        assertTrue(authorizationChecked.isCompleted)
        assertFalse("a revoked request must never be enqueued", enqueued.isCompleted)
    }

    @Test
    fun dispatchAdmissionReleasesGateBeforeNetworkResponseCompletes(): Unit = runBlocking {
        val enqueued = CompletableDeferred<Unit>()
        val mutationEntered = CompletableDeferred<Unit>()

        val admitted = AssistantProviderDispatchGate.dispatchIfAuthorized(
            authorize = { true },
            enqueue = { enqueued.complete(Unit) }
        )
        assertTrue(admitted)
        enqueued.await()

        val mutation = async {
            AssistantProviderDispatchGate.withMutationLock {
                mutationEntered.complete(Unit)
            }
        }
        mutationEntered.await()
        mutation.await()
    }

    @Test
    fun failedAuthorizationNeverInvokesEnqueue() = runBlocking {
        var enqueueCount = 0
        val admitted = AssistantProviderDispatchGate.dispatchIfAuthorized(
            authorize = { false },
            enqueue = { enqueueCount++ }
        )
        assertFalse(admitted)
        assertTrue(enqueueCount == 0)
    }
}
