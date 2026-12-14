package devcoop.occount.payment.api.wallet

import devcoop.occount.core.common.auth.AuthHeaders
import devcoop.occount.payment.api.support.ApiAdviceHandler
import devcoop.occount.payment.application.exception.InvalidTeamRewardException
import devcoop.occount.payment.application.exception.TeamRewardEligibilityUnavailableException
import devcoop.occount.payment.application.exception.TeamRewardKeyConflictException
import devcoop.occount.payment.application.exception.TeamRewardNotEligibleException
import devcoop.occount.payment.application.exception.TeamRewardOverflowException
import devcoop.occount.payment.application.exception.TeamRewardTeamNotFoundException
import devcoop.occount.payment.application.exception.TeamRewardWalletNotFoundException
import devcoop.occount.payment.application.usecase.teamreward.GrantTeamRewardUseCase
import devcoop.occount.payment.application.usecase.teamreward.TeamRewardResult
import devcoop.occount.web.auth.AuthPrincipalArgumentResolver
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.http.MediaType
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import tools.jackson.databind.PropertyNamingStrategies
import tools.jackson.module.kotlin.jacksonMapperBuilder

class AdminTeamRewardControllerTest {
    private val useCase = mock(GrantTeamRewardUseCase::class.java)
    private val mapper = jacksonMapperBuilder().propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE).build()
    private val mvc = MockMvcBuilders.standaloneSetup(AdminTeamRewardController(useCase))
        .setControllerAdvice(ApiAdviceHandler())
        .setCustomArgumentResolvers(AuthPrincipalArgumentResolver())
        .setMessageConverters(JacksonJsonHttpMessageConverter(mapper))
        .build()
    private val path = "/wallet/admin/teams/12/rewards"
    private val body = """{"amount":3000000000,"operation_key":"award:123","reason":"winner"}"""

    @Test
    fun `credits target team using gateway principal and returns snake case ledger result`() {
        `when`(useCase.grant(12, 91, 3000000000L, "award:123", "winner"))
            .thenReturn(TeamRewardResult(80, 3000000001L, 3))
        mvc.perform(post(path).header(AuthHeaders.AUTHENTICATED_USER_ID, "91").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.tx_id").value(80))
            .andExpect(jsonPath("$.funding_round").value(3))
            .andExpect(jsonPath("$.balance_after").value(3000000001L))
    }

    @Test
    fun `omitted reason maps to null`() {
        `when`(useCase.grant(12, 91, 10, "k", null)).thenReturn(TeamRewardResult(1, 10, 1))
        mvc.perform(post(path).header(AuthHeaders.AUTHENTICATED_USER_ID, "91").contentType(MediaType.APPLICATION_JSON)
            .content("""{"amount":10,"operation_key":"k"}"""))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.tx_id").value(1))
    }

    @Test
    fun `role claim without gateway identity cannot grant reward`() {
        mvc.perform(post(path).header("X-Role", "ADMIN").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isUnauthorized)
        verifyNoInteractions(useCase)
    }

    @Test
    fun `invalid JSON inputs never reach grant`() {
        val invalid = listOf(
            body.replace("operation_key", "operationKey"),
            body.replace("award:123", "   "),
            body.replace("award:123", "\u00e9"),
            body.replace("\"award:123\"", "123"),
            body.replace("\"winner\"", "true"),
            body.replace("award:123", "a".repeat(129)),
            body.replace("winner", "a".repeat(501)),
            body.replace("3000000000", "0"),
            body.replace("3000000000", "1.5"),
            body.replace("3000000000", "9223372036854775808"),
        )
        for (payload in invalid) {
            mvc.perform(post(path).header(AuthHeaders.AUTHENTICATED_USER_ID, "91").contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isBadRequest)
        }
        verifyNoInteractions(useCase)
    }

    @Test
    fun `reward failures retain meaningful HTTP status and safe error message`() {
        val failures = listOf(
            InvalidTeamRewardException() to 400,
            TeamRewardTeamNotFoundException() to 404,
            TeamRewardWalletNotFoundException() to 404,
            TeamRewardKeyConflictException() to 409,
            TeamRewardNotEligibleException() to 409,
            TeamRewardOverflowException() to 409,
            TeamRewardEligibilityUnavailableException() to 503,
        )
        for ((failure, code) in failures) {
            org.mockito.Mockito.doThrow(failure).`when`(useCase).grant(12, 91, 3000000000L, "award:123", "winner")
            mvc.perform(post(path).header(AuthHeaders.AUTHENTICATED_USER_ID, "91").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().`is`(code))
                .andExpect(jsonPath("$.message").value(failure.message))
        }
    }
}
