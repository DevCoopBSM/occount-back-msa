package devcoop.occount.gateway.api.presentation

import org.springframework.http.HttpMethod
import org.springframework.stereotype.Component

@Component
class AuthenticationPolicy {
    private val rules = authenticationRules {
        rule("/api/v3/actuator/**").permitAll()
        // 키오스크 QR 승인은 폰 웹의 회원 토큰(ACCESS_TOKEN)으로만 호출한다. KIOSK_TOKEN 으로 승인하면
        // 비밀번호·PIN 없이 키오스크 토큰을 계속 재발급받을 수 있다. /auth/** permitAll 보다 먼저 매칭돼야 한다.
        rule(HttpMethod.POST, "/api/v3/auth/kiosk/qr-sessions/{sessionId}/approve").memberOnly()
        rule("/api/v3/auth").permitAll()
        rule("/api/v3/auth/**").permitAll()

        rule(HttpMethod.GET, "/api/v3/items/without-barcode").permitAll()
        rule(HttpMethod.GET, "/api/v3/items/categories").permitAll()
        rule(HttpMethod.GET, "/api/v3/items/{barcode}").permitAll()
        rule(HttpMethod.GET, "/api/v3/items").permitAll()
        rule(HttpMethod.GET, "/api/v3/ari-pick").permitAll()
        rule(HttpMethod.GET, "/api/v3/ari-pick/stats").permitAll()
        rule(HttpMethod.GET, "/api/v3/ari-pick/foods").permitAll()
        rule(HttpMethod.GET, "/api/v3/ari-pick/blocked-keywords").adminOnly()
        rule(HttpMethod.POST, "/api/v3/ari-pick/blocked-keywords").adminOnly()
        rule(HttpMethod.DELETE, "/api/v3/ari-pick/blocked-keywords/{keywordId}").adminOnly()
        rule(HttpMethod.GET, "/api/v3/ari-pick/{proposalId}").permitAll()
        rule(HttpMethod.PATCH, "/api/v3/ari-pick/{proposalId}/approve").adminOnly()
        rule(HttpMethod.PATCH, "/api/v3/ari-pick/{proposalId}/reject").adminOnly()
        rule(HttpMethod.PATCH, "/api/v3/ari-pick/{proposalId}/pending").adminOnly()
        rule(HttpMethod.DELETE, "/api/v3/ari-pick/{proposalId}/admin").adminOnly()
        rule(HttpMethod.POST, "/api/v3/ari-pick").authenticated()
        rule(HttpMethod.DELETE, "/api/v3/ari-pick/{proposalId}").authenticated()
        rule(HttpMethod.POST, "/api/v3/ari-pick/{proposalId}/like").authenticated()

        rule(HttpMethod.GET, "/api/v3/contributions/deposit-requests").adminOnly()
        rule(HttpMethod.PATCH, "/api/v3/contributions/deposit-requests/{requestId}/approve").adminOnly()
        rule(HttpMethod.PATCH, "/api/v3/contributions/deposit-requests/{requestId}/reject").adminOnly()
        rule(HttpMethod.GET, "/api/v3/contributions/withdrawal-requests").adminOnly()
        rule(HttpMethod.PATCH, "/api/v3/contributions/withdrawal-requests/{requestId}/approve").adminOnly()
        rule(HttpMethod.PATCH, "/api/v3/contributions/withdrawal-requests/{requestId}/reject").adminOnly()
        rule(HttpMethod.GET, "/api/v3/users").adminOnly()
        rule("/api/v3/users/**").authenticated()
        rule("/api/v3/contributions/**").authenticated()
        rule(HttpMethod.POST, "/api/v3/orders").optionalAuth()
        rule(HttpMethod.GET, "/api/v3/orders").authenticated()
        rule(HttpMethod.POST, "/api/v3/orders/{orderId}/cancel").optionalAuth()
        rule(HttpMethod.GET, "/api/v3/orders/sales-ranking").authenticated()
        rule(HttpMethod.GET, "/api/v3/orders/admin/{orderId}/receipt").webAdminOnly()
        rule(HttpMethod.GET, "/api/v3/orders/{orderId}/receipt").authenticated()
        rule(HttpMethod.GET, "/api/v3/orders/{orderId}").optionalAuth()
        rule(HttpMethod.GET, "/api/v3/orders/{orderId}/stream").optionalAuth()
        rule("/api/v3/orders/**").authenticated()
        rule("/api/v3/payments/**").authenticated()
        rule("/api/v3/points/**").authenticated()
        rule("/api/v3/wallet/admin/**").adminOnly()
        rule("/api/v3/wallet/**").authenticated()
        rule("/api/v3/inquiries/admin/**").adminOnly()
        rule("/api/v3/inquiries/**").authenticated()

        rule(HttpMethod.POST, "/api/v3/items").adminOnly()
        rule(HttpMethod.PUT, "/api/v3/items/{id}").adminOnly()
        rule(HttpMethod.DELETE, "/api/v3/items/{id}").adminOnly()
    }

    fun resolveAccess(method: HttpMethod?, path: String): AuthenticationRule.Access {
        if (method == null || method == HttpMethod.OPTIONS) {
            return AuthenticationRule.Access.PERMIT_ALL
        }

        return rules
            .firstOrNull { it.matches(method, path) }
            ?.access
            ?: AuthenticationRule.Access.AUTHENTICATED
    }

    private fun authenticationRules(init: AuthenticationRulesBuilder.() -> Unit): List<AuthenticationRule> {
        return AuthenticationRulesBuilder().apply(init).build()
    }
}
