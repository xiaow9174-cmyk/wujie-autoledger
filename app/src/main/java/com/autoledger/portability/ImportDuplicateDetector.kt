package com.autoledger.portability

import com.autoledger.data.local.TransactionEntity

/** Exact second-level content identity, plus source-scoped external IDs through fingerprints. */
class ImportDuplicateDetector(existing: List<TransactionEntity>) {
    private val fingerprints = existing.map { it.fingerprint }.toMutableSet()
    private val contents = existing.map { ImportIdentity.content(it.occurredAt, it.amount, it.transactionType, it.merchant) }.toMutableSet()
    fun accept(row: CanonicalImportTransaction): Boolean {
        val content = ImportIdentity.content(row.dateTime, row.amount, row.direction, row.merchant)
        val duplicate = row.importFingerprint in fingerprints || content in contents
        fingerprints.add(row.importFingerprint); contents.add(content)
        return !duplicate
    }
}
