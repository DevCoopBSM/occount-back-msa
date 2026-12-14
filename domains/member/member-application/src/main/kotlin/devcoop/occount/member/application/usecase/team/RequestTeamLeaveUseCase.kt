package devcoop.occount.member.application.usecase.team

import devcoop.occount.member.application.exception.InvalidTeamLeaveReasonException
import devcoop.occount.member.application.output.TeamRepository
import org.springframework.stereotype.Service

data class TeamLeaveRequest(val reason: String, val targetUserId: Long? = null)
data class TeamLeaveResponse(val requestId: Long)

@Service
class RequestTeamLeaveUseCase(private val teams: TeamRepository) {
    fun submit(teamId: Long, actorId: Long, request: TeamLeaveRequest): TeamLeaveResponse {
        val reason = request.reason.trim()
        if (reason.isEmpty() || reason.codePointCount(0, reason.length) > 500) {
            throw InvalidTeamLeaveReasonException()
        }
        return TeamLeaveResponse(teams.requestLeave(teamId, actorId, request.targetUserId ?: actorId, reason))
    }
}
