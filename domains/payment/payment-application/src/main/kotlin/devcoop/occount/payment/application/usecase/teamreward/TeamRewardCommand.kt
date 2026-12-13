package devcoop.occount.payment.application.usecase.teamreward

import devcoop.occount.payment.application.exception.InvalidTeamRewardException
import devcoop.occount.payment.application.exception.TeamRewardKeyConflictException

data class TeamRewardCommand(
    val teamId: Long,
    val adminId: Long,
    val amount: Long,
    val operationKey: String,
    val reason: String?,
) {
    init {
        if (teamId <= 0 || adminId <= 0 || amount <= 0 || operationKey.isBlank() ||
            operationKey.length > 128 || operationKey.any { it.code > 127 } ||
            (reason != null && reason.codePointCount(0, reason.length) > 500)
        ) throw InvalidTeamRewardException()
    }
}

data class TeamRewardResult(val txId: Long, val balanceAfter: Long, val fundingRound: Long)

data class RecordedTeamPoint(
    val teamId: Long,
    val kind: String,
    val adminId: Long?,
    val amount: Long,
    val reason: String?,
    val result: TeamRewardResult,
) {
    fun replay(command: TeamRewardCommand): TeamRewardResult {
        if (kind != "REWARD" || teamId != command.teamId || adminId != command.adminId ||
            amount != command.amount || reason != command.reason
        ) throw TeamRewardKeyConflictException()
        return result
    }
}
