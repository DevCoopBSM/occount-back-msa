package devcoop.occount.payment.application.output

import java.util.UUID

fun interface AdminWalletBatchRepository {
    /** Bind the immutable request before processing any recipient. */
    fun bind(adminId: Long, key: UUID, payloadHash: ByteArray): AdminWalletBatch
}

fun interface AdminWalletBatch {
    /** Called inside the wallet transaction. False means this user already committed. */
    fun claim(userId: Long): Boolean
}
