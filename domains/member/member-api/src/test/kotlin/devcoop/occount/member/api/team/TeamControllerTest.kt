package devcoop.occount.member.api.team

import devcoop.occount.core.common.auth.AuthHeaders
import devcoop.occount.core.common.error.ErrorMessage
import devcoop.occount.core.common.exception.BusinessBaseException
import devcoop.occount.member.api.support.mockMvc
import devcoop.occount.member.application.exception.TeamInactiveException
import devcoop.occount.member.application.exception.TeamLeaderRequiredException
import devcoop.occount.member.application.exception.TeamLeaveAlreadyRequestedException
import devcoop.occount.member.application.exception.TeamLeaveGraceExpiredException
import devcoop.occount.member.application.exception.TeamLeaveTypeForbiddenException
import devcoop.occount.member.application.exception.TeamMembershipNotFoundException
import devcoop.occount.member.application.exception.TeamNotFoundException
import devcoop.occount.member.application.output.TeamEligibility
import devcoop.occount.member.application.output.TeamRepository
import devcoop.occount.member.application.query.GetTeamEligibilityQueryService
import devcoop.occount.member.application.usecase.team.RequestTeamLeaveUseCase
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class TeamControllerTest {
    private val repository = RecordingTeams()
    private val mvc = mockMvc(
        TeamLeaveController(RequestTeamLeaveUseCase(repository)),
        TeamEligibilityController(GetTeamEligibilityQueryService(repository)),
    )
    private val leave = "/users/me/teams/12/leave-requests"

    private fun submit(body: String) = mvc.perform(post(leave)
        .header(AuthHeaders.AUTHENTICATED_USER_ID, "21")
        .contentType(MediaType.APPLICATION_JSON).content(body))

    @Test
    fun `leave defaults to principal while an explicit target never replaces the actor`() {
        submit("""{"reason":"  leaving  "}""").andExpect(status().isCreated)
            .andExpect(jsonPath("$.request_id").value(45))
        assertEquals(Submission(12, 21, 21, "leaving"), repository.submission)
        submit("""{"reason":" removal ","target_user_id":34}""").andExpect(status().isCreated)
        assertEquals(Submission(12, 21, 34, "removal"), repository.submission)
    }

    @Test
    fun `missing principal cannot submit even with identity in body`() {
        mvc.perform(post(leave).contentType(MediaType.APPLICATION_JSON)
            .content("""{"reason":"remove", "requested_by":21,"target_user_id":34}"""))
            .andExpect(status().isUnauthorized)
        assertNull(repository.submission)
    }

    @Test
    fun `reason is mandatory and length applies after trimming`() {
        for (body in listOf("{}", """{"reason":null}""", """{"reason":"${"x".repeat(501)}"}""")) {
            submit(body).andExpect(status().isBadRequest)
        }
        submit("""{"reason":" \u0085\t\u2003"}""").andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value(ErrorMessage.INVALID_TEAM_LEAVE_REASON.message))
        assertNull(repository.submission)
        val limit = "\uD83C\uDF31".repeat(500)
        submit("""{"reason":" $limit "}""").andExpect(status().isCreated)
        assertEquals(limit, repository.submission?.reason)
    }

    @Test
    fun `internal reward contract exposes only source team type and status`() {
        mvc.perform(get("/internal/teams/12/reward-eligibility")).andExpect(status().isOk)
            .andExpect(jsonPath("$.team_type").value("ADMIN"))
            .andExpect(jsonPath("$.status").value("CLOSING"))
        mvc.perform(get("/internal/teams/13/reward-eligibility")).andExpect(status().isNotFound)
            .andExpect(jsonPath("$.message").value(ErrorMessage.TEAM_NOT_FOUND.message))
    }

    @Test
    fun `business failures have distinct public statuses and explanation`() {
        for ((failure, code) in mapOf(
            TeamLeaderRequiredException() to 403, TeamLeaveTypeForbiddenException() to 403,
            TeamNotFoundException() to 404, TeamMembershipNotFoundException() to 404,
            TeamLeaveAlreadyRequestedException() to 409, TeamLeaveGraceExpiredException() to 409,
            TeamInactiveException() to 409,
        )) {
            repository.failure = failure
            submit("""{"reason":"leaving"}""").andExpect(status().`is`(code))
                .andExpect(jsonPath("$.message").value(failure.errorMessage.message))
        }
    }

    private data class Submission(val teamId: Long, val actorId: Long, val targetId: Long, val reason: String)
    private class RecordingTeams : TeamRepository {
        var submission: Submission? = null
        var failure: BusinessBaseException? = null
        override fun findEligibility(teamId: Long) = if (teamId == 12L) TeamEligibility("ADMIN", "CLOSING") else null
        override fun requestLeave(teamId: Long, actorId: Long, targetId: Long, reason: String): Long {
            failure?.let { throw it }
            submission = Submission(teamId, actorId, targetId, reason)
            return 45
        }
    }
}
