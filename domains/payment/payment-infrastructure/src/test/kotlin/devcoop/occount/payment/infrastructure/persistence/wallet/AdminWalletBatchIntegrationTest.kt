package devcoop.occount.payment.infrastructure.persistence.wallet

import devcoop.occount.payment.application.exception.AdminWalletKeyConflictException
import devcoop.occount.payment.application.output.ChargeLogRepository
import devcoop.occount.payment.application.output.WalletRepository
import devcoop.occount.payment.application.usecase.wallet.admincharge.AdminChargeCommand
import devcoop.occount.payment.application.usecase.wallet.admincharge.AdminChargeWalletUseCase
import devcoop.occount.payment.application.usecase.wallet.admincharge.WalletChargeProcessor
import devcoop.occount.payment.application.usecase.wallet.admindeduct.AdminDeductCommand
import devcoop.occount.payment.application.usecase.wallet.admindeduct.AdminDeductWalletUseCase
import devcoop.occount.payment.application.usecase.wallet.admindeduct.WalletDeductProcessor
import devcoop.occount.payment.domain.wallet.ChargeLog
import devcoop.occount.payment.domain.wallet.Wallet
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.context.annotation.Configuration
import org.springframework.data.domain.Pageable
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.transaction.annotation.EnableTransactionManagement
import java.io.File
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.SECONDS

class AdminWalletBatchIntegrationTest {
    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    class Transactions

    private val key = UUID.randomUUID()
    private val ds = DriverManagerDataSource("jdbc:h2:mem:$key;MODE=MySQL;LOCK_TIMEOUT=10000", "sa", "")
    private val connection = ds.connection
    private val db = JdbcTemplate(ds)
    private val context = AnnotationConfigApplicationContext()
    private lateinit var charges: AdminChargeWalletUseCase
    private lateinit var deductions: AdminDeductWalletUseCase
    private val charge = AdminChargeCommand(9, listOf(1L), 100, "grant", key)
    private val deduct = AdminDeductCommand(9, listOf(1L), 100, "reverse", key)
    private var failAfterLog: Long? = null

    @BeforeEach
    fun setUp() {
        val migration = File("../../../docker/mysql/migrations/20261217_admin_wallet_batch.sql")
        migration.readText().substringAfter("USE occount_payment;").split(';')
            .filter { it.isNotBlank() }.forEach { db.execute(it) }
        db.execute("CREATE TABLE balances (id BIGINT PRIMARY KEY, points INT NOT NULL)")
        db.execute("INSERT INTO balances VALUES (1, 100), (2, 100)")
        db.execute("CREATE TABLE history (id BIGINT, delta INT)")
        val wallets = object : WalletRepository {
            override fun findByUserId(userId: Long) = db.query(
                "SELECT points FROM balances WHERE id = ?",
                { rs, _ -> Wallet(userId, rs.getInt(1)) }, userId,
            ).singleOrNull()

            override fun save(wallet: Wallet): Wallet {
                db.update("UPDATE balances SET points = ? WHERE id = ?", wallet.point, wallet.userId)
                return wallet
            }

            override fun findAll(pageable: Pageable) = error("not used")
        }
        val logs = object : ChargeLogRepository {
            override fun save(chargeLog: ChargeLog): ChargeLog {
                db.update("INSERT INTO history VALUES (?, ?)", chargeLog.userId, chargeLog.pointTransaction.changeAmount)
                check(failAfterLog != chargeLog.userId)
                return chargeLog
            }

            override fun findByPaymentId(paymentId: Long) = error("not used")
            override fun findAll(pageable: Pageable) = error("not used")
            override fun findByUserId(userId: Long, pageable: Pageable) = error("not used")
            override fun saveAll(chargeLogs: List<ChargeLog>) = error("not used")
        }
        context.beanFactory.registerSingleton("wallets", wallets)
        context.beanFactory.registerSingleton("logs", logs)
        context.beanFactory.registerSingleton("batches", JdbcAdminWalletBatchRepository(db))
        context.beanFactory.registerSingleton("transactionManager", DataSourceTransactionManager(ds))
        context.register(
            Transactions::class.java, WalletChargeProcessor::class.java, WalletDeductProcessor::class.java,
            AdminChargeWalletUseCase::class.java, AdminDeductWalletUseCase::class.java,
        )
        context.refresh()
        charges = context.getBean(AdminChargeWalletUseCase::class.java)
        deductions = context.getBean(AdminDeductWalletUseCase::class.java)
    }

    @AfterEach
    fun close() {
        context.close()
        connection.close()
    }

    private fun assertState(points: List<Int>, deltas: List<Int>) {
        assertEquals(points, db.queryForList("SELECT points FROM balances ORDER BY id", Int::class.javaObjectType))
        assertEquals(deltas, db.queryForList("SELECT delta FROM history ORDER BY id", Int::class.javaObjectType))
        assertEquals(deltas.size, db.queryForObject("SELECT COUNT(*) FROM admin_wallet_success", Int::class.javaObjectType))
    }

    private fun race(action: () -> Int) {
        val pool = Executors.newFixedThreadPool(4)
        val start = CyclicBarrier(4)
        try {
            val calls = List(4) { pool.submit(Callable { start.await(10, SECONDS); action() }) }
            calls.forEach { assertEquals(1, it.get(20, SECONDS)) }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `concurrent charges all report success for one credit`() {
        race { charges.charge(charge).chargedCount }
        assertState(listOf(200, 100), listOf(100))
    }

    @Test
    fun `concurrent deductions replay success even when the balance has reached zero`() {
        race { deductions.deduct(deduct).deductedCount }
        assertState(listOf(0, 100), listOf(-100))
    }

    @Test
    fun `failed charge rolls back claim wallet and log while retry skips committed recipients`() {
        val batch = charge.copy(userIds = listOf(1L, 2L, 1L))
        failAfterLog = 2L
        assertEquals(1, charges.charge(batch).failedCount)
        assertState(listOf(200, 100), listOf(100))
        failAfterLog = null
        val retry = charges.charge(batch.copy(userIds = listOf(2L, 1L)))
        assertEquals(2, retry.chargedCount)
        assertEquals(listOf(2L, 1L), retry.results.map { it.userId })
        assertState(listOf(200, 200), listOf(100, 100))
    }

    @Test
    fun `deduct failure rolls back and frees its claim`() {
        failAfterLog = 1L
        assertEquals(1, deductions.deduct(deduct).failedCount)
        assertState(listOf(100, 100), emptyList())
        failAfterLog = null
        assertEquals(1, deductions.deduct(deduct).deductedCount)
        assertState(listOf(0, 100), listOf(-100))
    }

    @Test
    fun `key binds action amount exact reason and all recipients only for the issuing admin`() {
        assertEquals(1, charges.charge(charge).chargedCount)
        for (changed in listOf(
            charge.copy(amount = 99), charge.copy(reason = "Grant"), charge.copy(userIds = listOf(2L, 1L)),
        )) {
            assertThrows(AdminWalletKeyConflictException::class.java) { charges.charge(changed) }
        }
        assertThrows(AdminWalletKeyConflictException::class.java) { deductions.deduct(deduct.copy(reason = charge.reason)) }
        assertState(listOf(200, 100), listOf(100))
        assertEquals(1, charges.charge(charge.copy(adminId = 10)).chargedCount)
        assertState(listOf(300, 100), listOf(100, 100))
    }
}
