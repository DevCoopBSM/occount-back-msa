package devcoop.occount.member.infrastructure.persistence.team

import devcoop.occount.member.application.exception.TeamInactiveException
import devcoop.occount.member.application.exception.TeamLeaderRequiredException
import devcoop.occount.member.application.exception.TeamLeaveAlreadyRequestedException
import devcoop.occount.member.application.exception.TeamLeaveGraceExpiredException
import devcoop.occount.member.application.exception.TeamLeaveTypeForbiddenException
import devcoop.occount.member.application.exception.TeamMembershipNotFoundException
import devcoop.occount.member.application.exception.TeamNotFoundException
import devcoop.occount.member.application.output.TeamEligibility
import devcoop.occount.member.application.output.TeamRepository
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.support.GeneratedKeyHolder
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

@Repository
class TeamRepositoryImpl(private val jdbc: JdbcTemplate) : TeamRepository {
    override fun findEligibility(teamId: Long): TeamEligibility? = jdbc.query(
        "SELECT team_type, status FROM team WHERE team_id = ?",
        { rs, _ -> TeamEligibility(rs.getString("team_type"), rs.getString("status")) },
        teamId,
    ).singleOrNull()

    @Transactional
    override fun requestLeave(teamId: Long, actorId: Long, targetId: Long, reason: String): Long {
        val team = jdbc.query(
            "SELECT team_type, status, leader_user_id FROM team WHERE team_id = ? FOR UPDATE",
            { rs, _ -> LockedTeam(rs.getString("team_type"), rs.getString("status"), rs.getObject("leader_user_id") as Long?) },
            teamId,
        ).singleOrNull() ?: throw TeamNotFoundException()
        if (team.type != "USER") throw TeamLeaveTypeForbiddenException()
        if (team.status != "ACTIVE") throw TeamInactiveException()
        val removal = actorId != targetId
        if (removal && team.leaderId != actorId) throw TeamLeaderRequiredException()

        // The team lock serializes requests for both the leader and the target.
        val actorMembership = lockMembership(teamId, actorId)
        val targetMembership = if (removal) lockMembership(teamId, targetId) else actorMembership
        if (lockLeaveRequest(targetMembership) != null) throw TeamLeaveAlreadyRequestedException()
        val actorRequest = if (removal) lockLeaveRequest(actorMembership) else null

        // Sample UTC after lock waits so a blocked removal cannot use stale leader authority.
        val now = checkNotNull(jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime::class.java))
        if (actorRequest != null && (actorRequest.completed || !now.isBefore(actorRequest.requestedAt.plusDays(7)))) {
            throw TeamLeaveGraceExpiredException()
        }

        val keys = GeneratedKeyHolder()
        try {
            jdbc.update({ connection ->
                connection.prepareStatement(
                    """INSERT INTO team_leave_request (membership_id, requested_by, leave_type, reason, requested_at)
                       VALUES (?, ?, ?, ?, ?)""",
                    arrayOf("request_id"),
                ).apply {
                    setLong(1, targetMembership)
                    setLong(2, actorId)
                    setString(3, if (removal) "REMOVAL" else "VOLUNTARY")
                    setString(4, reason)
                    setObject(5, now)
                }
            }, keys)
        } catch (ex: DuplicateKeyException) {
            // membership_id is the only caller-controlled unique key on this insert.
            throw TeamLeaveAlreadyRequestedException()
        }
        return checkNotNull(keys.key).toLong()
    }

    private fun lockMembership(teamId: Long, userId: Long): Long = jdbc.query(
        "SELECT membership_id FROM team_member WHERE team_id = ? AND active_user_id = ? FOR UPDATE",
        { rs, _ -> rs.getLong("membership_id") }, teamId, userId,
    ).singleOrNull() ?: throw TeamMembershipNotFoundException()

    private fun lockLeaveRequest(membershipId: Long): LeaveRequest? = jdbc.query(
        "SELECT requested_at, completed_at FROM team_leave_request WHERE membership_id = ? FOR UPDATE",
        { rs, _ -> LeaveRequest(rs.getObject("requested_at", LocalDateTime::class.java), rs.getObject("completed_at") != null) },
        membershipId,
    ).singleOrNull()

    private data class LockedTeam(val type: String, val status: String, val leaderId: Long?)
    private data class LeaveRequest(val requestedAt: LocalDateTime, val completed: Boolean)
}
