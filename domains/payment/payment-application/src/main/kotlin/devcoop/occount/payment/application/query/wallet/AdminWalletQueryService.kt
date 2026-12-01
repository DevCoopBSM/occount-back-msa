package devcoop.occount.payment.application.query.wallet

import devcoop.occount.payment.application.output.WalletRepository
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service

@Service
class AdminWalletQueryService(
    private val walletRepository: WalletRepository,
) {
    fun findAll(pageable: Pageable): AdminWalletListResponse {
        val page = walletRepository.findAll(pageable)
        return AdminWalletListResponse(
            wallets = page.content.map { AdminWalletResult(userId = it.userId, point = it.point) },
            totalCount = page.totalElements,
            totalPages = page.totalPages,
            currentPage = page.number,
            pageSize = page.size,
        )
    }
}
