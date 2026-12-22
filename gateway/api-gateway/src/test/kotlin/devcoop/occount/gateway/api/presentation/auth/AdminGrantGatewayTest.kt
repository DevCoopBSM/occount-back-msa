package devcoop.occount.gateway.api.presentation.auth

import devcoop.occount.core.common.auth.AdminGrantScope
import devcoop.occount.core.common.auth.AdminGrantVerifier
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
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.mock.http.server.reactive.MockServerHttpRequest
import org.springframework.mock.web.server.MockServerWebExchange
import reactor.core.publisher.Mono
import tools.jackson.databind.json.JsonMapper
import java.security.KeyPairGenerator
import java.util.Base64
import java.util.UUID

class AdminGrantGatewayTest {
    private val key = Jwts.SIG.HS256.key().build()
    private val grantKeys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    private val verifier = AdminGrantVerifier(grantKeys.public)
    private val properties = JwtProperties(1000, 1000, "Bearer", "Authorization", Base64.getEncoder().encodeToString(key.encoded))
    private val filter = gateway(Base64.getEncoder().encodeToString(grantKeys.private.encoded))

    private fun gateway(privateKey: String) = GatewayAuthenticationFilter(
        AuthenticationPolicy(),
        JwtTokenAuthenticator(key, JwtTokenValidator(properties)),
        GatewayAuthenticatedRequestMutator(),
        AuthenticationFailureWriter(JsonMapper.builder().build()),
        privateKey,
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
        assertNull(headers.getFirst("X-Admin-Receipt-Proof"))
        assertTrue(verifier.valid(headers[AuthHeaders.ADMIN_GRANT]?.single(), "GET", AdminGrantScope.ORDER_RECEIPT, 7, "42"))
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

    @Test
    fun `wallet list and retry keep existing admin token access and issue different scopes`() {
        val key = UUID.randomUUID()
        val credential = token("ROLE_ADMIN", "KIOSK_TOKEN")
        val listed = request(credential, "/api/v3/wallet/admin/batches?page=1")
        val retried = request(credential, "/api/v3/wallet/admin/batches/${key.toString().uppercase()}/retry", HttpMethod.POST)
        val listProof = forwarded(filter, listed)[AuthHeaders.ADMIN_GRANT]?.single()
        val retryProof = forwarded(filter, retried)[AuthHeaders.ADMIN_GRANT]?.single()
        assertTrue(verifier.valid(listProof, "GET", AdminGrantScope.WALLET_BATCH_LIST, 7))
        assertTrue(verifier.valid(retryProof, "POST", AdminGrantScope.WALLET_BATCH_RETRY, 7, key.toString()))
        assertFalse(verifier.valid(listProof, "POST", AdminGrantScope.WALLET_BATCH_RETRY, 7, key.toString()))
        assertFalse(verifier.valid(retryProof, "POST", AdminGrantScope.WALLET_BATCH_RETRY, 999, key.toString()))
    }

    @Test
    fun `wallet member credentials and malformed UUIDs do not reach payment`() {
        val list = request(token("ROLE_MEMBER", "ACCESS_TOKEN"), "/api/v3/wallet/admin/batches")
        filter.filter(list) { error("must not forward") }.block()
        assertEquals(HttpStatus.FORBIDDEN, list.response.statusCode)

        val retry = request(token("ROLE_ADMIN", "ACCESS_TOKEN"), "/api/v3/wallet/admin/batches/not-a-uuid/retry", HttpMethod.POST)
        filter.filter(retry) { error("must not forward") }.block()
        assertEquals(HttpStatus.BAD_REQUEST, retry.response.statusCode)
    }

    @Test
    fun `missing or invalid private key only disables administrator grant routes`() {
        val credential = token("ROLE_ADMIN", "ACCESS_TOKEN")
        for (key in listOf("", "invalid")) {
            val disabled = gateway(key)
            for (exchange in listOf(
                request(credential),
                request(credential, "/api/v3/wallet/admin/batches"),
                request(credential, "/api/v3/wallet/admin/batches/${UUID.randomUUID()}/retry", HttpMethod.POST),
            )) {
                disabled.filter(exchange) { error("must not forward") }.block()
                assertEquals(HttpStatus.FORBIDDEN, exchange.response.statusCode)
            }
            val admin = forwarded(disabled, request(credential, "/api/v3/wallet/admin/points"))
            assertEquals("7", admin.getFirst(AuthHeaders.AUTHENTICATED_USER_ID))
            assertNull(admin.getFirst(AuthHeaders.ADMIN_GRANT))
            val public = forwarded(disabled, request(null, "/api/v3/actuator/health"))
            assertNull(public.getFirst(AuthHeaders.ADMIN_GRANT))
            assertNull(public.getFirst("X-Admin-Receipt-Proof"))
        }
    }

    private fun forwarded(gateway: GatewayAuthenticationFilter, exchange: MockServerWebExchange): HttpHeaders {
        var headers: HttpHeaders? = null
        gateway.filter(exchange) {
            headers = it.request.headers
            Mono.empty()
        }.block()
        return requireNotNull(headers)
    }

    private fun request(
        credential: String?,
        path: String = "/api/v3/orders/admin/42/receipt",
        method: HttpMethod = HttpMethod.GET,
    ): MockServerWebExchange {
        val builder = MockServerHttpRequest.method(method, path)
            .header(AuthHeaders.AUTHENTICATED_USER_ID, "999")
            .header(AuthHeaders.ADMIN_GRANT, "untrusted", "another")
            .header("X-Admin-Receipt-Proof", "retired")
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
