package devcoop.occount.payment.application.output

import devcoop.occount.payment.domain.wallet.Wallet
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface WalletRepository {
    fun findByUserId(userId: Long): Wallet?
    fun findAll(pageable: Pageable): Page<Wallet>
    fun save(wallet: Wallet): Wallet
}
