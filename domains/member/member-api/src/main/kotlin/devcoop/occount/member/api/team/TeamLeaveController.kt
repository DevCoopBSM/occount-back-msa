package devcoop.occount.member.api.team

import devcoop.occount.core.common.auth.AuthPrincipal
import devcoop.occount.core.common.auth.AuthUser
import devcoop.occount.member.application.usecase.team.RequestTeamLeaveUseCase
import devcoop.occount.member.application.usecase.team.TeamLeaveRequest
import devcoop.occount.member.application.usecase.team.TeamLeaveResponse
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@ConditionalOnProperty(prefix = "app.team-leave", name = ["enabled"], havingValue = "true", matchIfMissing = false)
class TeamLeaveController(private val leaveRequests: RequestTeamLeaveUseCase) {
    @PostMapping("/users/me/teams/{teamId}/leave-requests")
    @ResponseStatus(HttpStatus.CREATED)
    fun submit(
        @AuthUser principal: AuthPrincipal,
        @PathVariable teamId: Long,
        @RequestBody request: TeamLeaveRequest,
    ): TeamLeaveResponse = leaveRequests.submit(teamId, principal.userId, request)
}
