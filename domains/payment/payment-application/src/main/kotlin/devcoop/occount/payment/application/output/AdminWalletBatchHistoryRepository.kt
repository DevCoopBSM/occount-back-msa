package devcoop.occount.payment.application.output

import java.time.Instant
import java.util.UUID

interface AdminWalletBatchHistoryRepository {
    fun list(adminId: Long, offset: Long, size: Int): AdminWalletBatchPage
    fun find(adminId: Long, key: UUID): AdminWalletBatchSnapshot?
}

data class AdminWalletBatchPage(val batches: List<AdminWalletBatchSnapshot>, val totalCount: Long)

data class AdminWalletBatchSnapshot(
    val operationKey: UUID,
    val payload: AdminWalletBatchPayload,
    val createdAt: Instant,
    val completed: Boolean,
    val successfulUserIds: List<Long>,
)
