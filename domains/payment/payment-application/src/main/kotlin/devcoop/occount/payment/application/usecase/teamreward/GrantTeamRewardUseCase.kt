package devcoop.occount.payment.application.usecase.teamreward

import devcoop.occount.core.common.exception.BusinessBaseException
import devcoop.occount.payment.application.output.TeamRewardEligibilityPort
import devcoop.occount.payment.application.output.TeamRewardRepository
import org.springframework.dao.DuplicateKeyException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional

@Service
class GrantTeamRewardUseCase(
    private val repository: TeamRewardRepository,
    private val eligibility: TeamRewardEligibilityPort,
    private val writer: TeamRewardWriter,
) {
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    fun grant(teamId: Long, adminId: Long, amount: Long, operationKey: String, reason: String?): TeamRewardResult {
        val command = TeamRewardCommand(teamId, adminId, amount, operationKey, reason)
        fun replay() = repository.findByKey(operationKey)?.replay(command)
        replay()?.let { return it }

        try {
            eligibility.requireEligible(teamId)
        } catch (failure: BusinessBaseException) {
            // A concurrent grant may have committed before the eligibility response (e.g. team closed).
            return replay() ?: throw failure
        }
        return try {
            writer.grant(command)
        } catch (failure: DuplicateKeyException) {
            // Different wallets do not share a row lock. Resolve the global key after the loser rolls back.
            replay() ?: throw failure
        }
    }
}
