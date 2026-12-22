package devcoop.occount.payment.application.usecase.wallet.admincharge

import java.util.UUID

data class AdminChargeCommand(
    val adminId: Long,
    val userIds: List<Long>,
    val amount: Int,
    val reason: String,
    val operationKey: UUID? = null,
)
