package devcoop.occount.payment.application.usecase.wallet.admindeduct

data class AdminDeductCommand(
    val adminId: Long,
    val userIds: List<Long>,
    val amount: Int,
    val reason: String,
)
