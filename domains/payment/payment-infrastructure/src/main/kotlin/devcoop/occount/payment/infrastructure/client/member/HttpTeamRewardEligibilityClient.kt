package devcoop.occount.payment.infrastructure.client.member

import devcoop.occount.payment.application.exception.TeamRewardEligibilityUnavailableException
import devcoop.occount.payment.application.exception.TeamRewardNotEligibleException
import devcoop.occount.payment.application.exception.TeamRewardTeamNotFoundException
import devcoop.occount.payment.application.output.TeamRewardEligibilityPort
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.ObjectMapper
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

@Component
class HttpTeamRewardEligibilityClient(
    @Value("\${member.read-api.url}") baseUrl: String,
    objectMapper: ObjectMapper,
) : TeamRewardEligibilityPort {
    // Both a service origin and its /api/v3 base resolve to the same internal endpoint.
    private val teamsUrl = URI.create(baseUrl).resolve("/api/v3/internal/teams")
    private val reader = objectMapper.reader()
        .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)

    override fun requireEligible(teamId: Long) {
        val connection = URI.create("$teamsUrl/$teamId/reward-eligibility").toURL().openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 2000
            connection.readTimeout = 2000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/json")
            when (connection.responseCode) {
                HttpURLConnection.HTTP_NOT_FOUND -> throw TeamRewardTeamNotFoundException()
                HttpURLConnection.HTTP_OK -> {
                    val body = connection.inputStream.use { reader.readTree(it) }
                        ?: throw TeamRewardEligibilityUnavailableException()
                    val type = body.path("team_type")
                    val status = body.path("status")
                    if (!type.isString || !status.isString) throw TeamRewardEligibilityUnavailableException()
                    if (type.stringValue() != "ADMIN" || status.stringValue() != "ACTIVE") {
                        throw TeamRewardNotEligibleException()
                    }
                }
                else -> throw TeamRewardEligibilityUnavailableException()
            }
        } catch (_: IOException) {
            throw TeamRewardEligibilityUnavailableException()
        } catch (_: JacksonException) {
            throw TeamRewardEligibilityUnavailableException()
        } finally {
            connection.disconnect()
        }
    }
}
