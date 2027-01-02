package com.irminsul.codex.integration.assistant

import kotlinx.coroutines.sync.Mutex

/**
 * Process-wide linearization gate for provider-setting/credential mutations and HTTP
 * dispatch admission. The lock is held only until OkHttp accepts the call, never for
 * the network response. A revocation that wins the gate prevents dispatch; a dispatch
 * that wins is considered admitted before the later revocation.
 */
object AssistantProviderDispatchGate {
    private val mutex = Mutex()

    suspend fun <T> withMutationLock(block: suspend () -> T): T {
        mutex.lock()
        return try {
            block()
        } finally {
            mutex.unlock()
        }
    }

    suspend fun dispatchIfAuthorized(
        authorize: suspend () -> Boolean,
        enqueue: () -> Unit
    ): Boolean {
        mutex.lock()
        return try {
            if (!authorize()) false else {
                enqueue()
                true
            }
        } finally {
            mutex.unlock()
        }
    }
}

internal class AssistantProviderDispatchDeniedException : Exception()
