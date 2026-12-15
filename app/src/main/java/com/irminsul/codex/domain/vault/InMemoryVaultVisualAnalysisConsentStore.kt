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
    private val lock = Any()
    private val grants = linkedMapOf<String, VaultVisualAnalysisConsent>()

    init {
        require(ttlMillis in 1..MAX_TTL_MILLIS) { "Consent lifetime must be between 1 ms and 10 minutes." }
    }

    fun authorize(consent: VaultVisualAnalysisConsent): Boolean = synchronized(lock) {
        val now = clock()
        purgeExpired(now)
        if (!isWithinLifetime(consent, now)) return@synchronized false
        if (grants.containsKey(consent.consentId)) return@synchronized false
        grants[consent.consentId] = consent
        true
    }

    /** Revocation succeeds only while the grant is still pending dispatch. */
    fun revoke(consentId: String): Boolean = synchronized(lock) {
        grants.remove(consentId) != null
    }

    /** Pending grants are never reusable: successful verification removes the exact grant. */
    override suspend fun isCurrent(
        consent: VaultVisualAnalysisConsent,
        source: VaultExtractionSource
    ): Boolean = synchronized(lock) {
        val now = clock()
        purgeExpired(now)
        val stored = grants[consent.consentId] ?: return@synchronized false
        if (stored != consent || stored.sourceDocumentId != source.documentId ||
            stored.sourceRevision != source.revision || !isWithinLifetime(stored, now)) {
            return@synchronized false
        }
        grants.remove(consent.consentId)
        true
    }

    fun pendingCount(): Int = synchronized(lock) {
        purgeExpired(clock())
        grants.size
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
