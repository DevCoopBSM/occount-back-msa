package devcoop.occount.member.infrastructure.persistence.team

import devcoop.occount.member.application.exception.TeamRequestException
import devcoop.occount.member.application.exception.TeamRequestFailure
import devcoop.occount.member.application.output.TeamEligibility
import devcoop.occount.member.application.output.TeamRepository
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.aop.support.AopUtils
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Bean
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.test.context.jdbc.Sql
import org.springframework.test.context.jdbc.SqlConfig
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig
import org.springframework.transaction.annotation.EnableTransactionManagement
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.sql.DataSource

// MySQL's UTC_TIMESTAMP(6) samples the statement clock, not the transaction start.
fun utcTimestamp(precision: Int): LocalDateTime {
    require(precision == 6)
    return LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS)
}

@TestConfiguration(proxyBeanMethods = false)
@EnableTransactionManagement
class TeamJdbcTestConfig {
    @Bean
    fun dataSource(): DataSource = DriverManagerDataSource(
        "jdbc:h2:mem:team-${UUID.randomUUID()};MODE=MySQL;DB_CLOSE_DELAY=-1;TIME ZONE=UTC", "sa", "",
    )

    @Bean
    fun jdbcTemplate(dataSource: DataSource) = JdbcTemplate(dataSource)

    @Bean
    fun transactionManager(dataSource: DataSource) = DataSourceTransactionManager(dataSource)

    @Bean
    fun teamRepository(jdbc: JdbcTemplate): TeamRepository = TeamRepositoryImpl(jdbc)
}

@SpringJUnitConfig(TeamJdbcTestConfig::class)
@Sql("/team/leave-schema.sql", config = SqlConfig(transactionMode = SqlConfig.TransactionMode.ISOLATED))
@Execution(ExecutionMode.SAME_THREAD)
class TeamRepositoryIntegrationTest @Autowired constructor(
    private val repository: TeamRepository,
    private val jdbc: JdbcTemplate,
) {
    private fun team(id: Long = 1, type: String = "USER", status: String = "ACTIVE") {
        val creator = if (type == "USER") id + 100 else null
        jdbc.update(
            "INSERT INTO team(team_id,name,team_type,status,created_by,leader_user_id,join_code_digest) VALUES(?,?,?,?,?,?,?)",
            id, "team $id", type, status, creator, creator, creator?.let { ByteArray(32) { id.toByte() } },
        )
    }

    private fun member(id: Long, user: Long, team: Long = 1, ended: Boolean = false) {
        jdbc.update(
            "INSERT INTO team_member(membership_id,team_id,user_id,ended_at) VALUES(?,?,?,CASE WHEN ? THEN CURRENT_TIMESTAMP ELSE NULL END)",
            id, team, user, ended,
        )
    }

    private fun requests() = jdbc.queryForObject("SELECT COUNT(*) FROM team_leave_request", Int::class.java)!!

    private fun failure(expected: TeamRequestFailure, action: () -> Unit) {
        val before = requests()
        val ex = assertThrows(TeamRequestException::class.java) { action() }
        assertEquals(expected, ex.failure)
        assertEquals(before, requests())
    }

    @Test
    fun `eligibility reads type and status without requiring memberships`() {
        var id = 0L
        for (type in listOf("USER", "ADMIN")) {
            for (status in listOf("ACTIVE", "CLOSING", "CLOSED")) {
                team(++id, type, status)
                assertEquals(TeamEligibility(type, status), repository.findEligibility(id))
            }
        }
        assertNull(repository.findEligibility(999))
    }

    @Test
    fun `rejoined user requests against current membership without rewriting completed history`() {
        team()
        member(10, 202, ended = true)
        member(11, 202)
        jdbc.update("INSERT INTO team_leave_request(membership_id,requested_by,leave_type,reason,completed_at) VALUES(10,101,'REMOVAL','old',CURRENT_TIMESTAMP)")
        val history = jdbc.queryForList("SELECT * FROM team_leave_request WHERE membership_id=10")
        val memberships = jdbc.queryForList("SELECT * FROM team_member ORDER BY membership_id")

        val id = repository.requestLeave(1, 202, 202, "moving")

        assertEquals(2, requests())
        val row = jdbc.queryForMap("SELECT * FROM team_leave_request WHERE request_id=?", id)
        assertEquals(11L, row["membership_id"])
        assertEquals(202L, row["requested_by"])
        assertEquals("VOLUNTARY", row["leave_type"])
        assertEquals("moving", row["reason"])
        assertNotNull(row["requested_at"])
        assertNull(row["completed_at"])
        assertEquals(history, jdbc.queryForList("SELECT * FROM team_leave_request WHERE membership_id=10"))
        assertEquals(memberships, jdbc.queryForList("SELECT * FROM team_member ORDER BY membership_id"))
    }

    @Test
    fun `only active user teams accept requests`() {
        failure(TeamRequestFailure.TEAM_NOT_FOUND) { repository.requestLeave(1, 202, 202, "leave") }
        team(type = "ADMIN")
        member(1, 202)
        failure(TeamRequestFailure.TEAM_TYPE_FORBIDDEN) { repository.requestLeave(1, 202, 202, "leave") }
        for ((index, status) in listOf("CLOSING", "CLOSED").withIndex()) {
            val id = index + 2L
            team(id, status = status)
            member(id, 202, team = id)
            failure(TeamRequestFailure.TEAM_INACTIVE) { repository.requestLeave(id, 202, 202, "leave") }
        }
    }

    @Test
    fun `only current team members can be targeted and ordinary members cannot remove others`() {
        team()
        team(2)
        member(10, 101)
        member(11, 202, ended = true)
        member(12, 202, team = 2)
        member(13, 303)
        failure(TeamRequestFailure.MEMBERSHIP_NOT_FOUND) { repository.requestLeave(1, 101, 202, "remove") }
        failure(TeamRequestFailure.MEMBERSHIP_NOT_FOUND) { repository.requestLeave(1, 202, 202, "leave") }
        member(14, 202)
        failure(TeamRequestFailure.NOT_LEADER) { repository.requestLeave(1, 303, 202, "remove") }
        jdbc.update("UPDATE team_member SET ended_at=CURRENT_TIMESTAMP WHERE membership_id=10")
        failure(TeamRequestFailure.MEMBERSHIP_NOT_FOUND) { repository.requestLeave(1, 101, 202, "remove") }
    }

    @Test
    fun `leader retains removal authority during seven day grace`() {
        team()
        member(10, 101)
        member(11, 202)
        val leave = repository.requestLeave(1, 101, 101, "leaving")
        jdbc.update("UPDATE team_leave_request SET requested_at=DATEADD(MINUTE,-10079,CURRENT_TIMESTAMP) WHERE request_id=?", leave)
        val id = repository.requestLeave(1, 101, 202, "leader removal")
        val row = jdbc.queryForMap("SELECT * FROM team_leave_request WHERE request_id=?", id)
        assertEquals(11L, row["membership_id"])
        assertEquals(101L, row["requested_by"])
        assertEquals("REMOVAL", row["leave_type"])
        assertEquals("leader removal", row["reason"])
        assertNull(row["completed_at"])
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM team_member WHERE ended_at IS NULL", Int::class.java))
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `past deadline or completion revokes removal authority even if membership has no end date`(completed: Boolean) {
        team()
        member(10, 101)
        member(11, 202)
        val id = repository.requestLeave(1, 101, 101, "leaving")
        if (completed) {
            jdbc.update("UPDATE team_leave_request SET completed_at=CURRENT_TIMESTAMP WHERE request_id=?", id)
        } else {
            jdbc.update("UPDATE team_leave_request SET requested_at=DATEADD(DAY,-7,CURRENT_TIMESTAMP) WHERE request_id=?", id)
        }
        failure(TeamRequestFailure.ACTOR_GRACE_EXPIRED) { repository.requestLeave(1, 101, 202, "remove") }
    }

    @Test
    fun `any existing request for target membership is a conflict including expired and completed requests`() {
        team()
        member(10, 101)
        member(11, 202)
        val id = repository.requestLeave(1, 202, 202, "leaving")
        fun assertDuplicate() {
            failure(TeamRequestFailure.LEAVE_ALREADY_REQUESTED) { repository.requestLeave(1, 101, 202, "remove") }
            failure(TeamRequestFailure.LEAVE_ALREADY_REQUESTED) { repository.requestLeave(1, 202, 202, "again") }
        }
        assertDuplicate()
        jdbc.update("UPDATE team_leave_request SET requested_at=DATEADD(DAY,-7,CURRENT_TIMESTAMP) WHERE request_id=?", id)
        assertDuplicate()
        jdbc.update("UPDATE team_leave_request SET completed_at=CURRENT_TIMESTAMP WHERE request_id=?", id)
        assertDuplicate()
    }

    @Test
    fun `racing voluntary leave and leader removal commit one request and report one domain conflict`() {
        team()
        member(10, 101)
        member(11, 202)
        assertTrue(AopUtils.isAopProxy(repository), "The race requires the Spring-managed adapter")
        val start = CyclicBarrier(2)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val outcomes = listOf(101L, 202L).map { actor ->
                pool.submit(Callable {
                    start.await(10, TimeUnit.SECONDS)
                    actor to runCatching { repository.requestLeave(1, actor, 202, "by $actor") }
                })
            }.map { it.get(20, TimeUnit.SECONDS) }
            val (winner, success) = outcomes.single { it.second.isSuccess }
            val failure = outcomes.single { it.second.isFailure }.second.exceptionOrNull()
            assertEquals(TeamRequestFailure.LEAVE_ALREADY_REQUESTED, assertInstanceOf(TeamRequestException::class.java, failure).failure)
            assertEquals(1, requests())
            val row = jdbc.queryForMap("SELECT * FROM team_leave_request WHERE request_id=?", success.getOrThrow())
            assertEquals(11L, row["membership_id"])
            assertEquals(winner, row["requested_by"])
            assertEquals(if (winner == 101L) "REMOVAL" else "VOLUNTARY", row["leave_type"])
            assertEquals("by $winner", row["reason"])
        } finally {
            pool.shutdownNow()
            assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS))
        }
    }
}
