package devcoop.occount.gateway.api.presentation

import devcoop.occount.core.common.auth.AdminGrantScope
import devcoop.occount.core.common.auth.AdminGrantSigner
import devcoop.occount.core.common.auth.AuthHeaders
import devcoop.occount.core.common.exception.BusinessBaseException
import devcoop.occount.gateway.api.application.TokenAuthenticator
import org.springframework.beans.factory.annotation.Value
import org.springframework.cloud.gateway.filter.GatewayFilterChain
import org.springframework.cloud.gateway.filter.GlobalFilter
import org.springframework.core.Ordered
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.server.ServerWebExchange
import org.springframework.web.util.pattern.PathPatternParser
import reactor.core.publisher.Mono
import java.util.UUID

@Component
class GatewayAuthenticationFilter(
    private val authenticationPolicy: AuthenticationPolicy,
    private val tokenAuthenticator: TokenAuthenticator,
    private val authenticatedRequestMutator: GatewayAuthenticatedRequestMutator,
    private val authenticationFailureWriter: AuthenticationFailureWriter,
    @Value("\${ADMIN_GRANT_PRIVATE_KEY:}") adminGrantPrivateKey: String,
) : GlobalFilter, Ordered {
    private val grantSigner = AdminGrantSigner.fromBase64(adminGrantPrivateKey)

    override fun getOrder(): Int = Ordered.HIGHEST_PRECEDENCE

    override fun filter(exchange: ServerWebExchange, chain: GatewayFilterChain): Mono<Void> {
        val incoming = exchange.request
        val request = if (incoming.headers.containsHeader(AuthHeaders.ADMIN_GRANT) ||
            incoming.headers.containsHeader(LEGACY_RECEIPT_PROOF)
        ) {
            incoming.mutate().headers {
                it.remove(AuthHeaders.ADMIN_GRANT)
                it.remove(LEGACY_RECEIPT_PROOF)
            }.build()
        } else incoming
        val access = authenticationPolicy.resolveAccess(request.method, request.path.value())
        if (access == AuthenticationRule.Access.PERMIT_ALL) {
            return chain.filter(exchange.mutate().request(request).build())
        }

        if (access == AuthenticationRule.Access.OPTIONAL_AUTH) {
            val authHeader = request.headers.getFirst(HttpHeaders.AUTHORIZATION)
                ?: return chain.filter(
                    exchange.mutate().request(
                        request.mutate().headers { it.remove(AuthHeaders.AUTHENTICATED_USER_ID) }.build()
                    ).build()
                )

            val authenticatedUser = try {
                tokenAuthenticator.authenticate(authHeader)
            } catch (e: BusinessBaseException) {
                return authenticationFailureWriter.writeUnauthorized(exchange, e)
            }
            val mutatedRequest = authenticatedRequestMutator.mutate(request, authenticatedUser)
            return chain.filter(exchange.mutate().request(mutatedRequest).build())
        }

        val webAdmin = access == AuthenticationRule.Access.WEB_ADMIN_ONLY
        if (webAdmin) {
            exchange.response.beforeCommit {
                exchange.response.headers.setCacheControl("no-store")
                Mono.empty()
            }
        }

        val authenticatedUser = try {
            tokenAuthenticator.authenticate(request.headers.getFirst(HttpHeaders.AUTHORIZATION))
        } catch (e: BusinessBaseException) {
            return authenticationFailureWriter.writeUnauthorized(exchange, e)
        }

        if ((access == AuthenticationRule.Access.ADMIN_ONLY || webAdmin) && authenticatedUser.role != "ROLE_ADMIN") {
            return authenticationFailureWriter.writeForbidden(exchange)
        }

        if ((access == AuthenticationRule.Access.MEMBER_ONLY || webAdmin) && authenticatedUser.tokenType != MEMBER_TOKEN_TYPE) {
            return authenticationFailureWriter.writeForbidden(exchange)
        }

        val path = request.path
        val scopedGrant = when {
            webAdmin -> {
                val orderId = ADMIN_RECEIPT.matchAndExtract(path)?.uriVariables?.get("orderId")?.toLongOrNull()
                    ?: return authenticationFailureWriter.writeForbidden(exchange)
                grantSigner.issue(AdminGrantScope.ORDER_RECEIPT, authenticatedUser.userId, orderId.toString())
                    ?: return authenticationFailureWriter.writeForbidden(exchange)
            }
            access == AuthenticationRule.Access.ADMIN_ONLY && request.method == HttpMethod.GET && BATCH_LIST.matches(path) ->
                grantSigner.issue(AdminGrantScope.WALLET_BATCH_LIST, authenticatedUser.userId)
                    ?: return authenticationFailureWriter.writeForbidden(exchange)
            access == AuthenticationRule.Access.ADMIN_ONLY && request.method == HttpMethod.POST && BATCH_RETRY.matches(path) -> {
                val rawKey = BATCH_RETRY.matchAndExtract(path)?.uriVariables?.get("operationKey")
                val key = try {
                    UUID.fromString(rawKey.orEmpty().trim())
                } catch (_: IllegalArgumentException) {
                    exchange.response.statusCode = HttpStatus.BAD_REQUEST
                    return exchange.response.setComplete()
                }
                grantSigner.issue(AdminGrantScope.WALLET_BATCH_RETRY, authenticatedUser.userId, key.toString())
                    ?: return authenticationFailureWriter.writeForbidden(exchange)
            }
            else -> null
        }
        val builder = authenticatedRequestMutator.mutate(request, authenticatedUser)
            .mutate().headers { it.remove(AuthHeaders.KIOSK_ID) }
        if (scopedGrant != null) builder.header(AuthHeaders.ADMIN_GRANT, scopedGrant)
        val mutatedRequest = builder.build()
        return chain.filter(exchange.mutate().request(mutatedRequest).build())
    }

    private companion object {
        const val MEMBER_TOKEN_TYPE = "ACCESS_TOKEN"
        const val LEGACY_RECEIPT_PROOF = "X-Admin-Receipt-Proof"
        val ADMIN_RECEIPT = PathPatternParser.defaultInstance.parse("/api/v3/orders/admin/{orderId}/receipt")
        val BATCH_LIST = PathPatternParser.defaultInstance.parse("/api/v3/wallet/admin/batches")
        val BATCH_RETRY = PathPatternParser.defaultInstance.parse("/api/v3/wallet/admin/batches/{operationKey}/retry")
    }
}
