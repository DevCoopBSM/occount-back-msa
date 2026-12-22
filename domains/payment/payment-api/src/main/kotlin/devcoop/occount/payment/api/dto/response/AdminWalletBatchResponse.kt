package devcoop.occount.payment.api.dto.response

import devcoop.occount.payment.application.output.AdminWalletBatchAction
import devcoop.occount.payment.application.output.AdminWalletBatchSnapshot
import java.time.Instant
import java.util.UUID

data class AdminWalletBatchListResponse(val batches: List<AdminWalletBatchResponse>, val totalCount: Long)

data class AdminWalletBatchResponse(
    val operationKey: UUID,
    val action: AdminWalletBatchAction,
    val amount: Int,
    val reason: String,
    val createdAt: Instant,
    val completed: Boolean,
    val recipientIds: List<Long>,
    val successfulUserIds: List<Long>,
) {
    companion object {
        fun from(snapshot: AdminWalletBatchSnapshot) = AdminWalletBatchResponse(
            operationKey = snapshot.operationKey,
            action = snapshot.payload.action,
            amount = snapshot.payload.amount,
            reason = snapshot.payload.reason,
            createdAt = snapshot.createdAt,
            completed = snapshot.completed,
            recipientIds = snapshot.payload.userIds.distinct(),
            successfulUserIds = snapshot.successfulUserIds,
        )
    }
}
