package devcoop.occount.payment.domain.teamreward

data class TeamRewardWallet(val balance: Long, val fundingRound: Long, val status: String) {
    fun creditReward(amount: Long) = TeamRewardCredit(
        balanceAfter = Math.addExact(balance, amount),
        fundingRound = Math.incrementExact(fundingRound),
    )
}

data class TeamRewardCredit(val balanceAfter: Long, val fundingRound: Long)
