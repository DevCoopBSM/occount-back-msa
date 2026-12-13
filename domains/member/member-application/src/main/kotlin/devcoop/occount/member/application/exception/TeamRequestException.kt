package devcoop.occount.member.application.exception

enum class TeamRequestFailure(val description: String) {
    TEAM_NOT_FOUND("Team not found."),
    TEAM_TYPE_FORBIDDEN("Only user teams accept leave requests."),
    TEAM_INACTIVE("Team is not active."),
    NOT_LEADER("Only the current team leader may request another member's removal."),
    MEMBERSHIP_NOT_FOUND("Current team membership not found."),
    LEAVE_ALREADY_REQUESTED("A leave request already exists for this membership."),
    INVALID_REASON("Leave reason must contain 1 to 500 characters after trimming."),
    ACTOR_GRACE_EXPIRED("The requesting member's leave has taken effect."),
}

class TeamRequestException(val failure: TeamRequestFailure) : RuntimeException(failure.description)
