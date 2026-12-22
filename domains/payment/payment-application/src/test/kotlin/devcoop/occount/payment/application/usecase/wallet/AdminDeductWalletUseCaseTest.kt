package devcoop.occount.payment.application.usecase.wallet

import devcoop.occount.payment.application.output.AdminWalletBatchRepository
import devcoop.occount.payment.application.support.FakeChargeLogRepository
import devcoop.occount.payment.application.support.FakeWalletRepository
import devcoop.occount.payment.application.output.WalletRepository
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import devcoop.occount.payment.application.usecase.wallet.admindeduct.AdminDeductCommand
import devcoop.occount.payment.application.usecase.wallet.admindeduct.AdminDeductStatus
import devcoop.occount.payment.application.usecase.wallet.admindeduct.AdminDeductWalletUseCase
import devcoop.occount.payment.application.usecase.wallet.admindeduct.WalletDeductProcessor
import devcoop.occount.payment.domain.wallet.ChargeReason
import devcoop.occount.payment.domain.wallet.Wallet
import org.junit.jupiter.api.DisplayName
import org.springframework.dao.OptimisticLockingFailureException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AdminDeductWalletUseCaseTest {
    private val legacy = AdminWalletBatchRepository { _, _, _, _ -> error("Unkeyed requests must not bind a batch") }

    private fun useCaseWith(
        walletRepository: FakeWalletRepository,
        chargeLogRepository: FakeChargeLogRepository,
    ): AdminDeductWalletUseCase =
        AdminDeductWalletUseCase(WalletDeductProcessor(walletRepository, chargeLogRepository), legacy)

    @Test
    @DisplayName("여러 사용자에게서 차감하면 각 지갑 잔액이 줄고 모두 성공으로 보고된다")
    fun `deducts multiple wallets and reports all deducted`() {
        val walletRepository = FakeWalletRepository(
            wallets = mutableMapOf(
                1L to Wallet(userId = 1L, point = 1000),
                2L to Wallet(userId = 2L, point = 500),
            ),
        )
        val useCase = useCaseWith(walletRepository, FakeChargeLogRepository())

        val result = useCase.deduct(
            AdminDeductCommand(adminId = 99L, userIds = listOf(1L, 2L), amount = 500, reason = "오충전 회수"),
        )

        assertEquals(2, result.deductedCount)
        assertEquals(0, result.failedCount)
        assertEquals(500, walletRepository.findByUserId(1L)!!.point)
        assertEquals(0, walletRepository.findByUserId(2L)!!.point)
    }

    @Test
    @DisplayName("잔액이 부족한 사용자는 차감하지 않고 INSUFFICIENT_POINTS 실패로 보고한다")
    fun `reports insufficient points without deducting`() {
        val walletRepository = FakeWalletRepository(
            wallets = mutableMapOf(
                1L to Wallet(userId = 1L, point = 1000),
                2L to Wallet(userId = 2L, point = 100),
            ),
        )
        val chargeLogRepository = FakeChargeLogRepository()
        val useCase = useCaseWith(walletRepository, chargeLogRepository)

        val result = useCase.deduct(
            AdminDeductCommand(adminId = 99L, userIds = listOf(1L, 2L), amount = 300, reason = "회수"),
        )

        assertEquals(1, result.deductedCount)
        assertEquals(1, result.failedCount)
        assertEquals(100, walletRepository.findByUserId(2L)!!.point)
        val failed = result.results.single { it.status == AdminDeductStatus.FAILED }
        assertEquals(2L, failed.userId)
        assertEquals("INSUFFICIENT_POINTS", failed.message)
        assertEquals(listOf(1L), chargeLogRepository.savedLogs.map { it.userId })
    }

    @Test
    @DisplayName("지갑이 없는 사용자는 WALLET_NOT_FOUND 실패로 보고한다")
    fun `reports wallet not found`() {
        val useCase = useCaseWith(FakeWalletRepository(), FakeChargeLogRepository())

        val result = useCase.deduct(
            AdminDeductCommand(adminId = 99L, userIds = listOf(404L), amount = 100, reason = "회수"),
        )

        assertEquals("WALLET_NOT_FOUND", result.results.single().message)
    }

    @Test
    @DisplayName("차감 이력은 ADMIN 사유와 음수 변동액, 차감한 어드민 id로 기록된다")
    fun `records deduction as negative admin charge log`() {
        val walletRepository = FakeWalletRepository(
            wallets = mutableMapOf(1L to Wallet(userId = 1L, point = 1000)),
        )
        val chargeLogRepository = FakeChargeLogRepository()
        val useCase = useCaseWith(walletRepository, chargeLogRepository)

        useCase.deduct(
            AdminDeductCommand(adminId = 77L, userIds = listOf(1L), amount = 300, reason = "오충전 회수"),
        )

        val log = chargeLogRepository.savedLogs.single()
        assertEquals(ChargeReason.ADMIN, log.chargeReason)
        assertEquals("오충전 회수", log.detailReason)
        assertEquals(77L, log.chargedBy)
        assertEquals(1000, log.pointTransaction.beforePoint)
        assertEquals(-300, log.pointTransaction.changeAmount)
        assertEquals(700, log.pointTransaction.afterPoint)
    }

    @Test
    @DisplayName("중복된 사용자 id는 한 번만 차감한다")
    fun `deduplicates repeated user ids`() {
        val walletRepository = FakeWalletRepository(
            wallets = mutableMapOf(1L to Wallet(userId = 1L, point = 1000)),
        )
        val useCase = useCaseWith(walletRepository, FakeChargeLogRepository())

        val result = useCase.deduct(
            AdminDeductCommand(adminId = 1L, userIds = listOf(1L, 1L), amount = 100, reason = "회수"),
        )

        assertEquals(1, result.results.size)
        assertEquals(900, walletRepository.findByUserId(1L)!!.point)
    }

    @Test
    @DisplayName("예상치 못한 예외가 나도 해당 사용자만 실패로 보고하고 나머지 사용자는 계속 차감한다")
    fun `isolates unexpected exception and continues remaining users`() {
        val delegate = FakeWalletRepository(
            wallets = mutableMapOf(
                1L to Wallet(userId = 1L, point = 1000),
                2L to Wallet(userId = 2L, point = 1000),
                3L to Wallet(userId = 3L, point = 1000),
            ),
        )
        val walletRepository = object : WalletRepository {
            override fun findByUserId(userId: Long): Wallet? =
                if (userId == 2L) throw IllegalStateException("db down") else delegate.findByUserId(userId)
            override fun findAll(pageable: Pageable): Page<Wallet> = delegate.findAll(pageable)
            override fun save(wallet: Wallet): Wallet = delegate.save(wallet)
        }
        val useCase = AdminDeductWalletUseCase(WalletDeductProcessor(walletRepository, FakeChargeLogRepository()), legacy)

        val result = useCase.deduct(
            AdminDeductCommand(adminId = 1L, userIds = listOf(1L, 2L, 3L), amount = 100, reason = "회수"),
        )

        assertEquals(listOf(1L, 2L, 3L), result.results.map { it.userId })
        assertEquals(2, result.deductedCount)
        assertEquals("UNEXPECTED_ERROR", result.results.single { it.userId == 2L }.message)
        assertEquals(900, delegate.findByUserId(3L)!!.point)
    }

    @Test
    @DisplayName("동시 수정 충돌이 나면 해당 사용자만 실패로 격리한다")
    fun `isolates user on optimistic locking failure`() {
        val walletRepository = FakeWalletRepository(
            wallets = mutableMapOf(1L to Wallet(userId = 1L, point = 1000)),
            saveException = OptimisticLockingFailureException("concurrent update"),
        )
        val chargeLogRepository = FakeChargeLogRepository()
        val useCase = useCaseWith(walletRepository, chargeLogRepository)

        val result = useCase.deduct(
            AdminDeductCommand(adminId = 1L, userIds = listOf(1L), amount = 100, reason = "회수"),
        )

        assertEquals("CONCURRENT_MODIFICATION", result.results.single().message)
        assertTrue(chargeLogRepository.savedLogs.isEmpty())
    }
}
