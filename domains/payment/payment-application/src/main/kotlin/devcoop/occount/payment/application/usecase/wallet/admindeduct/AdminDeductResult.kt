package devcoop.occount.payment.application.usecase.wallet.admindeduct

data class AdminDeductResult(
    val results: List<AdminDeductItemResult>,
) {
    val deductedCount: Int get() = results.count { it.status == AdminDeductStatus.DEDUCTED }
    val failedCount: Int get() = results.count { it.status == AdminDeductStatus.FAILED }
}

data class AdminDeductItemResult(
    val userId: Long,
    val status: AdminDeductStatus,
    val message: String? = null,
) {
    companion object {
        fun deducted(userId: Long): AdminDeductItemResult =
            AdminDeductItemResult(userId, AdminDeductStatus.DEDUCTED)

        fun failed(userId: Long, message: String): AdminDeductItemResult =
            AdminDeductItemResult(userId, AdminDeductStatus.FAILED, message)
    }
}

enum class AdminDeductStatus {
    DEDUCTED,
    FAILED,
}
