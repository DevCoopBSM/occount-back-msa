package devcoop.occount.member.application.output

data class TeamEligibility(val teamType: String, val status: String)

interface TeamRepository {
    fun findEligibility(teamId: Long): TeamEligibility?
    fun requestLeave(teamId: Long, actorId: Long, targetId: Long, reason: String): Long
}
