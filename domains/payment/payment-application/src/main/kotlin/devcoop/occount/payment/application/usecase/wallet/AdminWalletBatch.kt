package devcoop.occount.payment.application.usecase.wallet

import devcoop.occount.payment.application.output.AdminWalletBatch
import devcoop.occount.payment.application.output.AdminWalletBatchRepository
import java.security.MessageDigest
import java.util.UUID

internal fun AdminWalletBatchRepository.bindBatch(
    adminId: Long,
    key: UUID?,
    action: String,
    recipients: List<Long>,
    amount: Int,
    reason: String,
): AdminWalletBatch? {
    if (key == null) return null
    // Recipients are already distinct; ordering affects only the report. Reason is exact, including whitespace.
    val payload = "$action:$amount:${recipients.sorted().joinToString(",")}:$reason"
    return bind(adminId, key, MessageDigest.getInstance("SHA-256").digest(payload.toByteArray()))
}
