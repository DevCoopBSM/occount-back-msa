package devcoop.occount.payment.application.output

import java.util.UUID

fun interface AdminWalletBatchRepository {
    /** Bind the immutable request before processing any recipient. */
    fun bind(adminId: Long, key: UUID, payloadHash: ByteArray, payload: AdminWalletBatchPayload): AdminWalletBatch
}

enum class AdminWalletBatchAction { CHARGE, DEDUCT }

data class AdminWalletBatchPayload(
    val action: AdminWalletBatchAction,
    val userIds: List<Long>,
    val amount: Int,
    val reason: String,
)

class AdminWalletBatch(
    private val onComplete: () -> Unit,
    private val onClaim: (Long) -> Boolean,
) {
    fun complete() = onComplete()

    /** Called inside the wallet transaction. False means this user already committed. */
    fun claim(userId: Long): Boolean = onClaim(userId)
}
