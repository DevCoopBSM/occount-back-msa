package devcoop.occount.member.application.query

import devcoop.occount.member.application.exception.TeamRequestException
import devcoop.occount.member.application.exception.TeamRequestFailure
import devcoop.occount.member.application.output.TeamEligibility
import devcoop.occount.member.application.output.TeamRepository
import org.springframework.stereotype.Service

@Service
class GetTeamEligibilityQueryService(private val teams: TeamRepository) {
    fun getEligibility(teamId: Long): TeamEligibility =
        teams.findEligibility(teamId) ?: throw TeamRequestException(TeamRequestFailure.TEAM_NOT_FOUND)
}
