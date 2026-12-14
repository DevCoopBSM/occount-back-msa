package devcoop.occount.payment.application.output

fun interface TeamRewardEligibilityPort {
    fun requireEligible(teamId: Long)
}
