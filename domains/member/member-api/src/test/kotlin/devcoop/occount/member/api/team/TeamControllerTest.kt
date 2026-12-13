package devcoop.occount.member.api.team

import devcoop.occount.core.common.auth.AuthHeaders
import devcoop.occount.member.api.support.mockMvc
import devcoop.occount.member.application.exception.TeamRequestException
import devcoop.occount.member.application.exception.TeamRequestFailure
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
        for (body in listOf("{}", """{"reason":null}""", """{"reason":"   "}""", """{"reason":"${"x".repeat(501)}"}""")) {
            submit(body).andExpect(status().isBadRequest)
        }
        assertNull(repository.submission)
        val limit = "x".repeat(500)
        submit("""{"reason":" $limit "}""").andExpect(status().isCreated)
        assertEquals(limit, repository.submission?.reason)
    }

    @Test
    fun `internal reward contract exposes only source team type and status`() {
        mvc.perform(get("/internal/teams/12/reward-eligibility")).andExpect(status().isOk)
            .andExpect(jsonPath("$.team_type").value("ADMIN"))
            .andExpect(jsonPath("$.status").value("CLOSING"))
        mvc.perform(get("/internal/teams/13/reward-eligibility")).andExpect(status().isNotFound)
    }

    @Test
    fun `business failures have distinct public statuses and explanation`() {
        for ((failure, code) in mapOf(
            TeamRequestFailure.NOT_LEADER to 403, TeamRequestFailure.TEAM_TYPE_FORBIDDEN to 403,
            TeamRequestFailure.TEAM_NOT_FOUND to 404, TeamRequestFailure.MEMBERSHIP_NOT_FOUND to 404,
            TeamRequestFailure.LEAVE_ALREADY_REQUESTED to 409, TeamRequestFailure.ACTOR_GRACE_EXPIRED to 409,
            TeamRequestFailure.TEAM_INACTIVE to 409,
        )) {
            repository.failure = failure
            submit("""{"reason":"leaving"}""").andExpect(status().`is`(code))
                .andExpect(jsonPath("$.message").value(failure.description))
        }
    }

    private data class Submission(val teamId: Long, val actorId: Long, val targetId: Long, val reason: String)
    private class RecordingTeams : TeamRepository {
        var submission: Submission? = null
        var failure: TeamRequestFailure? = null
        override fun findEligibility(teamId: Long) = if (teamId == 12L) TeamEligibility("ADMIN", "CLOSING") else null
        override fun requestLeave(teamId: Long, actorId: Long, targetId: Long, reason: String): Long {
            failure?.let { throw TeamRequestException(it) }
            submission = Submission(teamId, actorId, targetId, reason)
            return 45
        }
    }
}
