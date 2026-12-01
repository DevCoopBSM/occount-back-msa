package devcoop.occount.payment.api.dto.response

import devcoop.occount.payment.application.usecase.wallet.admindeduct.AdminDeductResult

data class AdminDeductWalletResponse(
    val deductedCount: Int,
    val failedCount: Int,
    val results: List<AdminDeductItemResponse>,
) {
    companion object {
        fun from(result: AdminDeductResult): AdminDeductWalletResponse =
            AdminDeductWalletResponse(
                deductedCount = result.deductedCount,
                failedCount = result.failedCount,
                results = result.results.map {
                    AdminDeductItemResponse(
                        userId = it.userId,
                        status = it.status.name,
                        message = it.message,
                    )
                },
            )
    }
}

data class AdminDeductItemResponse(
    val userId: Long,
    val status: String,
    val message: String?,
)
