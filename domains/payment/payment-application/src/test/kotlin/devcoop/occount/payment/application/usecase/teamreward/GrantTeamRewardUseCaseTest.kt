package devcoop.occount.payment.application.usecase.teamreward

import devcoop.occount.payment.application.exception.InvalidTeamRewardException
import devcoop.occount.payment.application.exception.TeamRewardKeyConflictException
import devcoop.occount.payment.application.exception.TeamRewardNotEligibleException
import devcoop.occount.payment.application.exception.TeamRewardOverflowException
import devcoop.occount.payment.application.exception.TeamRewardWalletNotFoundException
import devcoop.occount.payment.application.output.TeamRewardEligibilityPort
import devcoop.occount.payment.application.output.TeamRewardRepository
import devcoop.occount.payment.domain.teamreward.TeamRewardCredit
import devcoop.occount.payment.domain.teamreward.TeamRewardWallet
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class GrantTeamRewardUseCaseTest {
    private val repository = MemoryRewards()
    private var eligible = true
    private val rewards = GrantTeamRewardUseCase(repository, TeamRewardEligibilityPort {
        if (!eligible) throw TeamRewardNotEligibleException()
    }, TeamRewardWriter(repository))

    private fun grant(team: Long = 1, admin: Long = 7, amount: Long = 25, key: String = "first", reason: String? = null) =
        rewards.grant(team, admin, amount, key, reason)

    @Test
    fun `replay returns original ledger snapshot after subsequent credits and closure`() {
        val first = grant()
        assertEquals(TeamRewardResult(1, 25, 1), first)
        assertEquals(TeamRewardResult(2, 50, 2), grant(key = "second"))
        eligible = false
        repository.wallet = repository.wallet!!.copy(status = "CLOSED")
        assertEquals(first, grant())
        assertEquals(2, repository.ledger.size)
    }

    @Test
    fun `global key must match kind team actor amount and exact nullable reason`() {
        grant()
        assertThrows(TeamRewardKeyConflictException::class.java) { grant(team = 2) }
        assertThrows(TeamRewardKeyConflictException::class.java) { grant(admin = 8) }
        assertThrows(TeamRewardKeyConflictException::class.java) { grant(amount = 26) }
        assertThrows(TeamRewardKeyConflictException::class.java) { grant(reason = "") }
        repository.ledger["first"] = repository.ledger.getValue("first").copy(kind = "TOP_UP")
        assertThrows(TeamRewardKeyConflictException::class.java) { grant() }
        assertEquals(1, repository.ledger.size)
    }

    @Test
    fun `rejects invalid input without writing`() {
        listOf<() -> Unit>(
            { grant(amount = 0) }, { grant(amount = -1) }, { grant(team = 0) }, { grant(admin = 0) },
            { grant(key = " ") }, { grant(key = "x".repeat(129)) }, { grant(key = "\u00e9") },
            { grant(reason = "x".repeat(501)) },
        ).forEach { action -> assertThrows(InvalidTeamRewardException::class.java) { action() } }
        assertEquals(0, repository.ledger.size)
    }

    @Test
    fun `no paid cap and neither balance nor round may wrap`() {
        val first = grant(amount = Long.MAX_VALUE)
        assertEquals(Long.MAX_VALUE, first.balanceAfter)
        assertThrows(TeamRewardOverflowException::class.java) { grant(key = "overflow") }
        assertEquals(TeamRewardWallet(Long.MAX_VALUE, 1, "ACTIVE"), repository.wallet)
        repository.wallet = TeamRewardWallet(0, Long.MAX_VALUE, "ACTIVE")
        assertThrows(TeamRewardOverflowException::class.java) { grant(key = "overflow") }
        assertEquals(TeamRewardWallet(0, Long.MAX_VALUE, "ACTIVE"), repository.wallet)
        assertEquals(1, repository.ledger.size)
    }

    @Test
    fun `new credits require eligibility and existing active wallet`() {
        eligible = false
        assertThrows(TeamRewardNotEligibleException::class.java) { grant() }
        eligible = true
        for (status in listOf("CLOSING", "CLOSED")) {
            repository.wallet = TeamRewardWallet(0, 0, status)
            assertThrows(TeamRewardNotEligibleException::class.java) { grant() }
        }
        repository.wallet = null
        assertThrows(TeamRewardWalletNotFoundException::class.java) { grant() }
        assertNull(repository.wallet)
        assertEquals(0, repository.ledger.size)
    }

    private class MemoryRewards : TeamRewardRepository {
        var wallet: TeamRewardWallet? = TeamRewardWallet(0, 0, "ACTIVE")
        val ledger = mutableMapOf<String, RecordedTeamPoint>()

        override fun findByKey(operationKey: String) = ledger[operationKey]
        override fun lockWallet(teamId: Long) = wallet.takeIf { teamId == 1L }
        override fun saveReward(command: TeamRewardCommand, result: TeamRewardCredit): Long {
            val txId = ledger.size + 1L
            wallet = wallet!!.copy(balance = result.balanceAfter, fundingRound = result.fundingRound)
            ledger[command.operationKey] = RecordedTeamPoint(command.teamId, "REWARD", command.adminId,
                command.amount, command.reason, TeamRewardResult(txId, result.balanceAfter, result.fundingRound))
            return txId
        }
    }
}
