package devcoop.occount.member.api.team

import devcoop.occount.member.application.output.TeamEligibility
import devcoop.occount.member.application.query.GetTeamEligibilityQueryService
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController

@RestController
class TeamEligibilityController(private val teams: GetTeamEligibilityQueryService) {
    @GetMapping("/internal/teams/{teamId}/reward-eligibility")
    fun getEligibility(@PathVariable teamId: Long): TeamEligibility = teams.getEligibility(teamId)
}
