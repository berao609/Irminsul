package com.irminsul.codex.domain.vault

/**
 * Process-local, one-shot authorization cache. Grants are intentionally not persisted: process
 * death requires a new confirmation, avoiding stale permissions surviving source/provider changes.
 *
 * Call [authorize] only after a UI has disclosed the exact source, selected targets, task, and
 * provider/model destination. [isCurrent] atomically consumes the grant immediately before dispatch.
 */
class InMemoryVaultVisualAnalysisConsentStore(
    private val clock: () -> Long = System::currentTimeMillis,
    private val ttlMillis: Long = DEFAULT_TTL_MILLIS
) : VaultVisualAnalysisConsentVerifier {
    private val grants = linkedMapOf<String, VaultVisualAnalysisConsent>()

    init {
        require(ttlMillis in 1..MAX_TTL_MILLIS) { "Consent lifetime must be between 1 ms and 10 minutes." }
    }

    @Synchronized
    fun authorize(consent: VaultVisualAnalysisConsent): Boolean {
        val now = clock()
        purgeExpired(now)
        if (!isWithinLifetime(consent, now)) return false
        if (grants.containsKey(consent.consentId)) return false
        grants[consent.consentId] = consent
        return true
    }

    /** Revocation succeeds only while the grant is still pending dispatch. */
    @Synchronized
    fun revoke(consentId: String): Boolean = grants.remove(consentId) != null

    /** Pending grants are never reusable: successful verification removes the exact grant. */
    @Synchronized
    override suspend fun isCurrent(
        consent: VaultVisualAnalysisConsent,
        source: VaultExtractionSource
    ): Boolean {
        val now = clock()
        purgeExpired(now)
        val stored = grants[consent.consentId] ?: return false
        if (stored != consent || stored.sourceDocumentId != source.documentId ||
            stored.sourceRevision != source.revision || !isWithinLifetime(stored, now)) {
            return false
        }
        grants.remove(consent.consentId)
        return true
    }

    @Synchronized
    fun pendingCount(): Int {
        purgeExpired(clock())
        return grants.size
    }

    private fun isWithinLifetime(consent: VaultVisualAnalysisConsent, now: Long): Boolean {
        val age = now - consent.issuedAtEpochMillis
        return age >= 0 && age <= ttlMillis
    }

    private fun purgeExpired(now: Long) {
        grants.entries.removeAll { (_, grant) -> !isWithinLifetime(grant, now) }
    }

    companion object {
        const val DEFAULT_TTL_MILLIS = 5 * 60 * 1000L
        const val MAX_TTL_MILLIS = 10 * 60 * 1000L
    }
}
