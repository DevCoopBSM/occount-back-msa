package devcoop.occount.payment.application.query.wallet

import devcoop.occount.payment.application.support.FakeWalletRepository
import devcoop.occount.payment.domain.wallet.Wallet
import org.junit.jupiter.api.DisplayName
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import kotlin.test.Test
import kotlin.test.assertEquals

class AdminWalletQueryServiceTest {
    @Test
    @DisplayName("전체 지갑 잔액을 페이징 메타와 함께 반환한다")
    fun `returns wallet points with paging meta`() {
        val repository = FakeWalletRepository(
            wallets = (1L..5L).associateWith { Wallet(userId = it, point = (it * 100).toInt()) }.toMutableMap(),
        )
        val service = AdminWalletQueryService(repository)

        val response = service.findAll(PageRequest.of(0, 2, Sort.by(Sort.Direction.DESC, "point")))

        assertEquals(listOf(5L, 4L), response.wallets.map { it.userId })
        assertEquals(listOf(500, 400), response.wallets.map { it.point })
        assertEquals(5L, response.totalCount)
        assertEquals(3, response.totalPages)
        assertEquals(0, response.currentPage)
        assertEquals(2, response.pageSize)
    }
}
