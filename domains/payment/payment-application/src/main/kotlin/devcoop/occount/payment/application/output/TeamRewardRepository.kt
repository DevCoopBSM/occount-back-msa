package devcoop.occount.payment.application.output

import devcoop.occount.payment.application.usecase.teamreward.RecordedTeamPoint
import devcoop.occount.payment.application.usecase.teamreward.TeamRewardCommand
import devcoop.occount.payment.domain.teamreward.TeamRewardCredit
import devcoop.occount.payment.domain.teamreward.TeamRewardWallet

interface TeamRewardRepository {
    fun findByKey(operationKey: String): RecordedTeamPoint?
    fun lockWallet(teamId: Long): TeamRewardWallet?
    fun saveReward(command: TeamRewardCommand, result: TeamRewardCredit): Long
}
