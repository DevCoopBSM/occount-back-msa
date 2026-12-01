package devcoop.occount.payment.application.support

import devcoop.occount.payment.application.output.WalletRepository
import devcoop.occount.payment.domain.wallet.Wallet
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable

class FakeWalletRepository(
    private val wallets: MutableMap<Long, Wallet> = mutableMapOf(),
    private val saveException: RuntimeException? = null,
) : WalletRepository {
    val savedWallets = mutableListOf<Wallet>()

    override fun findByUserId(userId: Long): Wallet? = wallets[userId]

    override fun findAll(pageable: Pageable): Page<Wallet> {
        val order = pageable.sort.firstOrNull()
        val comparator: Comparator<Wallet> = when (order?.property) {
            "point" -> compareBy { it.point }
            else -> compareBy { it.userId }
        }
        val sorted = wallets.values.sortedWith(if (order == null || order.isAscending) comparator else comparator.reversed())
        val from = (pageable.pageNumber * pageable.pageSize).coerceAtMost(sorted.size)
        val to = (from + pageable.pageSize).coerceAtMost(sorted.size)
        return PageImpl(sorted.subList(from, to), pageable, sorted.size.toLong())
    }

    override fun save(wallet: Wallet): Wallet {
        saveException?.let { throw it }
        wallets[wallet.userId] = wallet
        savedWallets += wallet
        return wallet
    }
}
