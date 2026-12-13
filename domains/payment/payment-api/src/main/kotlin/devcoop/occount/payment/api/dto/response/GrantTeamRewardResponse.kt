package devcoop.occount.payment.api.dto.response

import devcoop.occount.payment.application.usecase.teamreward.TeamRewardResult

data class GrantTeamRewardResponse(val txId: Long, val balanceAfter: Long, val fundingRound: Long) {
    companion object {
        fun from(result: TeamRewardResult) = GrantTeamRewardResponse(result.txId, result.balanceAfter, result.fundingRound)
    }
}
