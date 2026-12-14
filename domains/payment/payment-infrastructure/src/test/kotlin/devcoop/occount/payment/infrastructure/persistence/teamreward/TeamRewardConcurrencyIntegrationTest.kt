package devcoop.occount.payment.infrastructure.persistence.teamreward

import devcoop.occount.payment.application.exception.TeamRewardKeyConflictException
import devcoop.occount.payment.application.exception.TeamRewardNotEligibleException
import devcoop.occount.payment.application.exception.TeamRewardWalletNotFoundException
import devcoop.occount.payment.application.output.TeamRewardEligibilityPort
import devcoop.occount.payment.application.output.TeamRewardRepository
import devcoop.occount.payment.application.usecase.teamreward.GrantTeamRewardUseCase
import devcoop.occount.payment.application.usecase.teamreward.TeamRewardCommand
import devcoop.occount.payment.application.usecase.teamreward.TeamRewardResult
import devcoop.occount.payment.application.usecase.teamreward.TeamRewardWriter
import devcoop.occount.payment.domain.teamreward.TeamRewardCredit
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.aop.support.AopUtils
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.context.annotation.Configuration
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.transaction.annotation.EnableTransactionManagement
import java.sql.Connection
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.TimeUnit.SECONDS

class TeamRewardConcurrencyIntegrationTest {
    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    class Transactions

    private val prefix = UUID.randomUUID().toString()
    private val a = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE - 1)
    private val b = a + 1
    private val context = AnnotationConfigApplicationContext()
    private lateinit var connection: Connection
    private lateinit var db: JdbcTemplate
    private lateinit var grants: GrantTeamRewardUseCase
    private var eligibility: (Long) -> Unit = {}
    private var beforeSave: () -> Unit = {}
    private var duplicateInsert = false

    @BeforeEach
    fun setUp() {
        val url = System.getenv("TEAM_REWARD_TEST_JDBC_URL")
        val ds = if (url == null) {
            DriverManagerDataSource("jdbc:h2:mem:$prefix;MODE=MySQL;LOCK_TIMEOUT=10000", "sa", "")
        } else {
            require(url.startsWith("jdbc:mysql://"))
            DriverManagerDataSource(url, requireNotNull(System.getenv("TEAM_REWARD_TEST_JDBC_USERNAME")),
                requireNotNull(System.getenv("TEAM_REWARD_TEST_JDBC_PASSWORD")))
        }
        connection = ds.connection // Keep the per-test H2 database alive between transactions.
        db = JdbcTemplate(ds)
        db.execute("""CREATE TABLE IF NOT EXISTS team_point (
            team_id BIGINT PRIMARY KEY, balance BIGINT NOT NULL DEFAULT 0, funding_round BIGINT NOT NULL DEFAULT 0,
            status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE') ENGINE=InnoDB""")
        db.execute("""CREATE TABLE IF NOT EXISTS team_point_history (
            tx_id BIGINT AUTO_INCREMENT PRIMARY KEY, team_id BIGINT NOT NULL, kind VARCHAR(16) NOT NULL,
            delta BIGINT NOT NULL, balance_after BIGINT NOT NULL, actor_user_id BIGINT, funding_round BIGINT NOT NULL,
            reason VARCHAR(500), operation_key VARBINARY(128) NOT NULL UNIQUE,
            occurred_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6), FOREIGN KEY (team_id) REFERENCES team_point(team_id)
            ) ENGINE=InnoDB""")

        val jdbc = JdbcTeamRewardRepository(db)
        val repository = object : TeamRewardRepository by jdbc {
            override fun saveReward(command: TeamRewardCommand, result: TeamRewardCredit): Long {
                beforeSave()
                val id = jdbc.saveReward(command, result)
                // Force a real ledger constraint failure after the wallet and history writes.
                if (duplicateInsert) jdbc.saveReward(command, result)
                return id
            }
        }
        context.beanFactory.registerSingleton("repository", repository)
        context.beanFactory.registerSingleton("eligibility", TeamRewardEligibilityPort { eligibility(it) })
        context.beanFactory.registerSingleton("transactionManager", DataSourceTransactionManager(ds))
        context.register(Transactions::class.java, TeamRewardWriter::class.java, GrantTeamRewardUseCase::class.java)
        context.refresh()
        assertTrue(AopUtils.isAopProxy(context.getBean(TeamRewardWriter::class.java)))
        grants = context.getBean(GrantTeamRewardUseCase::class.java)
    }

    @AfterEach
    fun tearDown() {
        try {
            if (context.isActive) {
                db.update("DELETE FROM team_point_history WHERE team_id IN (?, ?)", a, b)
                db.update("DELETE FROM team_point WHERE team_id IN (?, ?)", a, b)
            }
        } finally {
            context.close()
            if (::connection.isInitialized) connection.close()
        }
    }

    private fun seed(id: Long) {
        db.update("INSERT INTO team_point(team_id, balance, funding_round) VALUES (?, 100, 4)", id)
    }

    private fun grant(id: Long = a, amount: Long = 7, key: String = "reward") =
        grants.grant(id, 91, amount, "$prefix-$key", "award")

    private fun assertWallet(id: Long, balance: Long, round: Long, status: String = "ACTIVE") {
        val actual = db.query("SELECT balance, funding_round, status FROM team_point WHERE team_id = ?",
            { rs, _ -> Triple(rs.getLong(1), rs.getLong(2), rs.getString(3)) }, id)
        assertEquals(listOf(Triple(balance, round, status)), actual)
    }

    private data class Row(val team: Long, val key: String, val amount: Long, val result: TeamRewardResult)

    private fun history(): List<Row> = db.query("""SELECT * FROM team_point_history WHERE team_id IN (?, ?)
        ORDER BY funding_round""", { rs, _ ->
        assertEquals("REWARD", rs.getString("kind"))
        assertEquals(91L, rs.getLong("actor_user_id"))
        assertEquals("award", rs.getString("reason"))
        Row(rs.getLong("team_id"), rs.getBytes("operation_key").decodeToString(), rs.getLong("delta"),
            TeamRewardResult(rs.getLong("tx_id"), rs.getLong("balance_after"), rs.getLong("funding_round")))
    }, a, b)

    private fun race(first: () -> TeamRewardResult, second: () -> TeamRewardResult): List<Result<TeamRewardResult>> {
        val pool = Executors.newFixedThreadPool(2)
        return try {
            listOf(first, second).map { call -> pool.submit(Callable { runCatching(call) }) }
                .map { it.get(30, SECONDS) }
        } finally {
            pool.shutdownNow()
            check(pool.awaitTermination(30, SECONDS))
        }
    }

    @Test
    fun `same wallet and key returns the same committed grant to both callers`() {
        seed(a)
        val barrier = CyclicBarrier(2)
        eligibility = { barrier.await(10, SECONDS); Unit } // Both preflight lookups missed the key.
        val (first, second) = race({ grant() }, { grant() }).map { it.getOrThrow() }
        assertEquals(first, second)
        assertEquals(TeamRewardResult(first.txId, 107, 5), first)
        assertWallet(a, 107, 5)
        assertEquals(listOf(Row(a, "$prefix-reward", 7, first)), history())
    }

    @Test
    fun `distinct keys serialize into consecutive rounds and running balances`() {
        seed(a)
        val barrier = CyclicBarrier(2)
        eligibility = { barrier.await(10, SECONDS); Unit }
        val amounts = listOf(7L, 13L)
        val results = race({ grant(amount = 7, key = "7") }, { grant(amount = 13, key = "13") })
        val expected = amounts.zip(results).map { (amount, result) -> Row(a, "$prefix-$amount", amount, result.getOrThrow()) }
            .sortedBy { it.result.fundingRound }
        assertNotEquals(expected[0].result.txId, expected[1].result.txId)
        assertEquals(listOf(5L, 6L), expected.map { it.result.fundingRound })
        assertEquals(listOf(100 + expected.first().amount, 120L), expected.map { it.result.balanceAfter })
        assertWallet(a, 120, 6)
        assertEquals(expected, history())
    }

    @Test
    fun `global key collision rolls back the losing wallet update`() {
        seed(a)
        seed(b)
        val barrier = CyclicBarrier(2)
        beforeSave = { barrier.await(10, SECONDS); Unit } // Both writers hold their wallet lock and found no ledger row.
        val results = listOf(a, b).zip(race({ grant(a) }, { grant(b) }))
        val (winner, result) = results.single { it.second.isSuccess }
        val (loser, failed) = results.single { it.second.isFailure }
        assertInstanceOf(TeamRewardKeyConflictException::class.java, failed.exceptionOrNull())
        assertWallet(winner, 107, 5)
        assertWallet(loser, 100, 4)
        val success = result.getOrThrow()
        assertEquals(TeamRewardResult(success.txId, 107, 5), success)
        assertEquals(listOf(Row(winner, "$prefix-reward", 7, success)), history())
    }

    @Test
    fun `committed grant replays after close but a new key cannot credit the closed wallet`() {
        seed(a)
        val original = grant()
        db.update("UPDATE team_point SET status = 'CLOSED' WHERE team_id = ?", a)
        eligibility = { throw TeamRewardNotEligibleException() }
        assertEquals(original, grant())
        eligibility = {} // Even stale external eligibility cannot reopen a locally closed wallet.
        assertThrows(TeamRewardNotEligibleException::class.java) { grant(key = "new") }
        assertWallet(a, 107, 5, "CLOSED")
        assertEquals(listOf(Row(a, "$prefix-reward", 7, original)), history())
    }

    @Test
    fun `failed ledger write leaves neither wallet credit nor operation key`() {
        seed(a)
        duplicateInsert = true
        assertThrows(DuplicateKeyException::class.java) { grant() }
        assertWallet(a, 100, 4)
        assertEquals(emptyList<Row>(), history())
        duplicateInsert = false
        val retry = grant()
        assertWallet(a, 107, 5)
        assertEquals(listOf(Row(a, "$prefix-reward", 7, retry)), history())
    }

    @Test
    fun `eligible team without a wallet does not create either row`() {
        assertThrows(TeamRewardWalletNotFoundException::class.java) { grant() }
        assertEquals(0L, db.queryForObject("SELECT COUNT(*) FROM team_point WHERE team_id = ?", Long::class.java, a))
        assertEquals(emptyList<Row>(), history())
    }
}
