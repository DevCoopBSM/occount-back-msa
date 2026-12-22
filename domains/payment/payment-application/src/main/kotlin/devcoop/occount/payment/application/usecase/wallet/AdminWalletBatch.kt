package devcoop.occount.payment.application.usecase.wallet

import devcoop.occount.payment.application.output.AdminWalletBatch
import devcoop.occount.payment.application.output.AdminWalletBatchPayload
import devcoop.occount.payment.application.output.AdminWalletBatchRepository
import java.security.MessageDigest
import java.util.UUID

internal fun AdminWalletBatchRepository.bindBatch(
    adminId: Long,
    key: UUID?,
    payload: AdminWalletBatchPayload,
): AdminWalletBatch? {
    if (key == null) return null
    // Keep the existing key equivalence rules; persist the first submitted payload as-is.
    val recipients = payload.userIds.toSortedSet().joinToString(",")
    val canonical = "${payload.action}:${payload.amount}:$recipients:${payload.reason}"
    val hash = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray())
    return bind(adminId, key, hash, payload)
}
