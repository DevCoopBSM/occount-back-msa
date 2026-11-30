package devcoop.occount.payment.application.query.wallet

data class AdminWalletListResponse(
    val wallets: List<AdminWalletResult>,
    val totalCount: Long,
    val totalPages: Int,
    val currentPage: Int,
    val pageSize: Int,
)

data class AdminWalletResult(
    val userId: Long,
    val point: Int,
)
