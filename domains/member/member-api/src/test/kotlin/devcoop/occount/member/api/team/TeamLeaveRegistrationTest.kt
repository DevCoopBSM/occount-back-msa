package devcoop.occount.member.api.team

import devcoop.occount.core.common.auth.AuthHeaders
import devcoop.occount.member.api.support.mockMvc
import devcoop.occount.member.application.output.TeamEligibility
import devcoop.occount.member.application.output.TeamRepository
import devcoop.occount.member.application.query.GetTeamEligibilityQueryService
import devcoop.occount.member.application.usecase.team.RequestTeamLeaveUseCase
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.NullSource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.http.MediaType
import org.springframework.test.context.support.TestPropertySourceUtils
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.web.bind.annotation.RestController

class TeamLeaveRegistrationTest {
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = ["false", "true"])
    fun `only explicit opt-in registers leave while eligibility remains available`(flag: String?) {
        AnnotationConfigApplicationContext().use { context ->
            if (flag != null) {
                TestPropertySourceUtils.addInlinedPropertiesToEnvironment(context, "app.team-leave.enabled=$flag")
            }
            context.beanFactory.registerSingleton("teams", object : TeamRepository {
                override fun findEligibility(teamId: Long) = TeamEligibility("ADMIN", "CLOSING")
                override fun requestLeave(teamId: Long, actorId: Long, targetId: Long, reason: String) = 45L
            })
            context.register(RequestTeamLeaveUseCase::class.java, GetTeamEligibilityQueryService::class.java)
            context.register(TeamLeaveController::class.java, TeamEligibilityController::class.java)
            context.refresh()

            val mvc = mockMvc(*context.getBeansWithAnnotation(RestController::class.java).values.toTypedArray())
            mvc.perform(get("/internal/teams/12/reward-eligibility")).andExpect(status().isOk)
            mvc.perform(post("/users/me/teams/12/leave-requests")
                .header(AuthHeaders.AUTHENTICATED_USER_ID, "21")
                .contentType(MediaType.APPLICATION_JSON).content("""{"reason":"leaving"}"""))
                .andExpect(if (flag == "true") status().isCreated else status().isNotFound)
        }
    }
}
