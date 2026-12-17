package devcoop.occount.payment.application.usecase.wallet.admindeduct

import java.util.UUID

data class AdminDeductCommand(
    val adminId: Long,
    val userIds: List<Long>,
    val amount: Int,
    val reason: String,
    val operationKey: UUID? = null,
)
