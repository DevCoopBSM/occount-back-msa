package devcoop.occount.gateway.api.presentation.auth

import devcoop.occount.core.common.auth.AdminReceiptProof
import devcoop.occount.core.common.auth.AuthHeaders
import devcoop.occount.gateway.api.infrastructure.JwtProperties
import devcoop.occount.gateway.api.infrastructure.JwtTokenAuthenticator
import devcoop.occount.gateway.api.infrastructure.JwtTokenValidator
import devcoop.occount.gateway.api.presentation.AuthenticationFailureWriter
import devcoop.occount.gateway.api.presentation.AuthenticationPolicy
import devcoop.occount.gateway.api.presentation.GatewayAuthenticatedRequestMutator
import devcoop.occount.gateway.api.presentation.GatewayAuthenticationFilter
import io.jsonwebtoken.Jwts
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.mock.http.server.reactive.MockServerHttpRequest
import org.springframework.mock.web.server.MockServerWebExchange
import reactor.core.publisher.Mono
import tools.jackson.databind.json.JsonMapper
import java.util.Base64

class AdminReceiptGatewayTest {
    private val key = Jwts.SIG.HS256.key().build()
    private val proof = AdminReceiptProof(key.encoded)
    private val properties = JwtProperties(1000, 1000, "Bearer", "Authorization", Base64.getEncoder().encodeToString(key.encoded))
    private val filter = GatewayAuthenticationFilter(
        AuthenticationPolicy(),
        JwtTokenAuthenticator(key, JwtTokenValidator(properties)),
        GatewayAuthenticatedRequestMutator(),
        AuthenticationFailureWriter(JsonMapper.builder().build()),
        proof,
    )

    @Test
    fun `only a signed admin web token yields a scoped gateway proof`() {
        val exchange = request(token("ROLE_ADMIN", "ACCESS_TOKEN"))
        var forwarded: HttpHeaders? = null
        filter.filter(exchange) {
            forwarded = it.request.headers
            Mono.empty()
        }.block()
        val headers = requireNotNull(forwarded)
        assertEquals(listOf("7"), headers[AuthHeaders.AUTHENTICATED_USER_ID])
        assertNull(headers.getFirst(HttpHeaders.AUTHORIZATION))
        assertNull(headers.getFirst(AuthHeaders.KIOSK_ID))
        assertTrue(proof.valid(headers[AuthHeaders.ADMIN_RECEIPT_PROOF]?.single(), 7, 42))
    }

    @Test
    fun `spoofed headers never substitute for valid admin web credentials`() {
        for ((credential, status) in listOf(
            null to HttpStatus.UNAUTHORIZED,
            "Bearer invalid" to HttpStatus.UNAUTHORIZED,
            token("ROLE_USER", "ACCESS_TOKEN") to HttpStatus.FORBIDDEN,
            token("ROLE_ADMIN", "KIOSK_TOKEN") to HttpStatus.FORBIDDEN,
            token("ROLE_ADMIN", null) to HttpStatus.FORBIDDEN,
        )) {
            val exchange = request(credential)
            filter.filter(exchange) { error("must not forward") }.block()
            assertEquals(status, exchange.response.statusCode)
            assertEquals("no-store", exchange.response.headers.cacheControl)
        }
    }

    private fun request(credential: String?): MockServerWebExchange {
        val builder = MockServerHttpRequest.get("/api/v3/orders/admin/42/receipt")
            .header(AuthHeaders.AUTHENTICATED_USER_ID, "999")
            .header(AuthHeaders.ADMIN_RECEIPT_PROOF, "fake", "another")
            .header("X-Authenticated-User-Role", "ROLE_ADMIN")
            .header(AuthHeaders.KIOSK_ID, "kiosk")
        if (credential != null) builder.header(HttpHeaders.AUTHORIZATION, credential)
        return MockServerWebExchange.from(builder.build())
    }

    private fun token(role: String, type: String?): String {
        val jwt = Jwts.builder().subject("7").claim("role", role).claim("tokenType", type).signWith(key).compact()
        return "Bearer $jwt"
    }
}
