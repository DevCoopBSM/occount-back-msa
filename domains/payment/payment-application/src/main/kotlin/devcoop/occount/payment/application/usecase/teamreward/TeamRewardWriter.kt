package devcoop.occount.payment.application.usecase.teamreward

import devcoop.occount.payment.application.exception.TeamRewardNotEligibleException
import devcoop.occount.payment.application.exception.TeamRewardOverflowException
import devcoop.occount.payment.application.exception.TeamRewardWalletNotFoundException
import devcoop.occount.payment.application.output.TeamRewardRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Transactional

@Service
class TeamRewardWriter(private val repository: TeamRewardRepository) {
    @Transactional(isolation = Isolation.READ_COMMITTED)
    fun grant(command: TeamRewardCommand): TeamRewardResult {
        val wallet = repository.lockWallet(command.teamId)
        // Check after taking the wallet lock: a waiter sees the prior grant's committed ledger snapshot.
        repository.findByKey(command.operationKey)?.let { return it.replay(command) }
        if (wallet == null) throw TeamRewardWalletNotFoundException()
        if (wallet.status != "ACTIVE") throw TeamRewardNotEligibleException()
        val credit = try {
            wallet.creditReward(command.amount)
        } catch (_: ArithmeticException) {
            throw TeamRewardOverflowException()
        }
        val txId = repository.saveReward(command, credit)
        return TeamRewardResult(txId, credit.balanceAfter, credit.fundingRound)
    }
}
