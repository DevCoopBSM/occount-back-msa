package devcoop.occount.payment.infrastructure.client.member

import com.sun.net.httpserver.HttpServer
import devcoop.occount.payment.application.exception.TeamRewardEligibilityUnavailableException
import devcoop.occount.payment.application.exception.TeamRewardNotEligibleException
import devcoop.occount.payment.application.exception.TeamRewardTeamNotFoundException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertTimeout
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class HttpTeamRewardEligibilityClientTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val client = HttpTeamRewardEligibilityClient("http://127.0.0.1:${server.address.port}/", jacksonObjectMapper())
    private val path = "/api/v3/internal/teams/42/reward-eligibility"

    @AfterEach
    fun stopServer() = server.stop(0)

    private fun respond(status: Int = 200, body: String) {
        server.createContext(path) { exchange ->
            exchange.use {
                if (it.requestURI.path != path || it.requestMethod != "GET") {
                    it.sendResponseHeaders(405, -1)
                } else {
                    val bytes = body.toByteArray()
                    it.responseHeaders.add("Content-Type", "application/json")
                    it.sendResponseHeaders(status, bytes.size.toLong())
                    it.responseBody.write(bytes)
                }
            }
        }
        server.start()
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "/", "/api/v3", "/api/v3/"])
    fun `allows exact ADMIN and ACTIVE over internal GET for both member base URLs`(suffix: String) {
        respond(body = """{"team_type":"ADMIN","status":"ACTIVE"}""")
        HttpTeamRewardEligibilityClient("http://127.0.0.1:${server.address.port}$suffix", jacksonObjectMapper())
            .requireEligible(42)
    }

    @ParameterizedTest
    @ValueSource(strings = [
        """{"team_type":"USER","status":"ACTIVE"}""",
        """{"team_type":"ADMIN","status":"INACTIVE"}""",
        """{"team_type":"admin","status":"ACTIVE"}""",
    ])
    fun `rejects any other eligibility combination`(body: String) {
        respond(body = body)
        assertThrows<TeamRewardNotEligibleException> { client.requireEligible(42) }
    }

    @ParameterizedTest
    @ValueSource(strings = [
        "null", "{}", "{", "",
        """{"teamType":"ADMIN","status":"ACTIVE"}""",
        """{"team_type":true,"status":"ACTIVE"}""",
        """{"team_type":"USER","team_type":"ADMIN","status":"ACTIVE"}""",
        """{"team_type":"ADMIN","status":"ACTIVE"} {}""",
    ])
    fun `invalid member response is unavailable not eligible`(body: String) {
        respond(body = body)
        assertThrows<TeamRewardEligibilityUnavailableException> { client.requireEligible(42) }
    }

    @Test
    fun `propagates missing team distinctly`() {
        respond(404, "{}")
        assertThrows<TeamRewardTeamNotFoundException> { client.requireEligible(42) }
    }

    @ParameterizedTest
    @ValueSource(ints = [302, 401, 500])
    fun `non success status cannot authorize even with eligible JSON`(code: Int) {
        respond(code, """{"team_type":"ADMIN","status":"ACTIVE"}""")
        assertThrows<TeamRewardEligibilityUnavailableException> { client.requireEligible(42) }
    }

    @Test
    fun `stalled member response fails closed`() {
        val release = CountDownLatch(1)
        server.createContext(path) { exchange ->
            exchange.use { release.await(8, TimeUnit.SECONDS) }
        }
        server.start()
        try {
            assertTimeout(Duration.ofSeconds(6)) {
                assertThrows<TeamRewardEligibilityUnavailableException> { client.requireEligible(42) }
            }
        } finally {
            release.countDown()
        }
    }
}
