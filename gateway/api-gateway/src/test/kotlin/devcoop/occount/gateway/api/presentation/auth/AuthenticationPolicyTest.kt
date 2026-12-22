package devcoop.occount.gateway.api.presentation.auth

import devcoop.occount.gateway.api.presentation.AuthenticationPolicy
import devcoop.occount.gateway.api.presentation.AuthenticationRule
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.http.HttpMethod

class AuthenticationPolicyTest {
    private val policy = AuthenticationPolicy()

    @Test
    fun `team rewards require admin but leave requests accept an authenticated member`() {
        assertEquals(
            AuthenticationRule.Access.ADMIN_ONLY,
            policy.resolveAccess(HttpMethod.POST, "/api/v3/wallet/admin/teams/42/rewards"),
        )
        assertEquals(
            AuthenticationRule.Access.AUTHENTICATED,
            policy.resolveAccess(HttpMethod.POST, "/api/v3/users/me/teams/42/leave-requests"),
        )
    }

    @Test
    fun `auth path is bypassed`() {
        assertEquals(AuthenticationRule.Access.PERMIT_ALL, policy.resolveAccess(HttpMethod.POST, "/api/v3/auth/login"))
    }

    @Test
    fun `kiosk qr session approve requires member token while kiosk calls are bypassed`() {
        assertEquals(
            AuthenticationRule.Access.MEMBER_ONLY,
            policy.resolveAccess(HttpMethod.POST, "/api/v3/auth/kiosk/qr-sessions/abc/approve"),
        )
        assertEquals(
            AuthenticationRule.Access.PERMIT_ALL,
            policy.resolveAccess(HttpMethod.POST, "/api/v3/auth/kiosk/qr-sessions"),
        )
        assertEquals(
            AuthenticationRule.Access.PERMIT_ALL,
            policy.resolveAccess(HttpMethod.GET, "/api/v3/auth/kiosk/qr-sessions/abc"),
        )
    }

    @Test
    fun `user list requires admin`() {
        assertEquals(AuthenticationRule.Access.ADMIN_ONLY, policy.resolveAccess(HttpMethod.GET, "/api/v3/users"))
    }

    @Test
    fun `user sub path still requires authentication`() {
        assertEquals(AuthenticationRule.Access.AUTHENTICATED, policy.resolveAccess(HttpMethod.GET, "/api/v3/users/me"))
    }

    @Test
    fun `wallet path requires authentication`() {
        assertEquals(AuthenticationRule.Access.AUTHENTICATED, policy.resolveAccess(HttpMethod.POST, "/api/v3/wallet/charge"))
    }

    @Test
    fun `wallet admin charge requires admin`() {
        assertEquals(
            AuthenticationRule.Access.ADMIN_ONLY,
            policy.resolveAccess(HttpMethod.POST, "/api/v3/wallet/admin/charge"),
        )
    }

    @Test
    fun `wallet admin charge history requires admin`() {
        assertEquals(
            AuthenticationRule.Access.ADMIN_ONLY,
            policy.resolveAccess(HttpMethod.GET, "/api/v3/wallet/admin/charges"),
        )
    }

    @Test
    fun `wallet admin batch history and retry require admin`() {
        assertEquals(
            AuthenticationRule.Access.ADMIN_ONLY,
            policy.resolveAccess(HttpMethod.GET, "/api/v3/wallet/admin/batches"),
        )
        assertEquals(
            AuthenticationRule.Access.ADMIN_ONLY,
            policy.resolveAccess(HttpMethod.POST, "/api/v3/wallet/admin/batches/ac2391e9-bdc2-4efd-848e-9c00f4894e4b/retry"),
        )
    }

    @Test
    fun `inquiry admin list requires admin`() {
        assertEquals(
            AuthenticationRule.Access.ADMIN_ONLY,
            policy.resolveAccess(HttpMethod.GET, "/api/v3/inquiries/admin"),
        )
    }

    @Test
    fun `inquiry admin detail requires admin`() {
        assertEquals(
            AuthenticationRule.Access.ADMIN_ONLY,
            policy.resolveAccess(HttpMethod.GET, "/api/v3/inquiries/admin/1"),
        )
    }

    @Test
    fun `inquiry self path still requires authentication`() {
        assertEquals(
            AuthenticationRule.Access.AUTHENTICATED,
            policy.resolveAccess(HttpMethod.GET, "/api/v3/inquiries"),
        )
    }

    @Test
    fun `inquiry user detail requires authentication not admin`() {
        assertEquals(
            AuthenticationRule.Access.AUTHENTICATED,
            policy.resolveAccess(HttpMethod.GET, "/api/v3/inquiries/42"),
        )
    }

    @Test
    fun `items list path is public`() {
        assertEquals(AuthenticationRule.Access.PERMIT_ALL, policy.resolveAccess(HttpMethod.GET, "/api/v3/items"))
    }

    @Test
    fun `public item lookup is bypassed`() {
        assertEquals(AuthenticationRule.Access.PERMIT_ALL, policy.resolveAccess(HttpMethod.GET, "/api/v3/items/88012341234"))
    }

    @Test
    fun `without barcode path is public`() {
        assertEquals(
            AuthenticationRule.Access.PERMIT_ALL,
            policy.resolveAccess(HttpMethod.GET, "/api/v3/items/without-barcode"),
        )
    }

    @Test
    fun `item creation requires admin`() {
        assertEquals(AuthenticationRule.Access.ADMIN_ONLY, policy.resolveAccess(HttpMethod.POST, "/api/v3/items"))
    }

    @Test
    fun `order creation allows optional auth`() {
        assertEquals(AuthenticationRule.Access.OPTIONAL_AUTH, policy.resolveAccess(HttpMethod.POST, "/api/v3/orders"))
    }

    @Test
    fun `order cancel allows optional auth`() {
        assertEquals(
            AuthenticationRule.Access.OPTIONAL_AUTH,
            policy.resolveAccess(HttpMethod.POST, "/api/v3/orders/order-1/cancel"),
        )
    }

    @Test
    fun `order stream allows optional auth`() {
        assertEquals(
            AuthenticationRule.Access.OPTIONAL_AUTH,
            policy.resolveAccess(HttpMethod.GET, "/api/v3/orders/order-1/stream"),
        )
    }

    @Test
    fun `order receipt requires authentication`() {
        assertEquals(
            AuthenticationRule.Access.AUTHENTICATED,
            policy.resolveAccess(HttpMethod.GET, "/api/v3/orders/order-1/receipt"),
        )
    }
    
    @Test
    fun `order sales ranking requires authentication`() {
        assertEquals(
            AuthenticationRule.Access.AUTHENTICATED,
            policy.resolveAccess(HttpMethod.GET, "/api/v3/orders/sales-ranking"),
        )
    }

    @Test
    fun `ari pick list path is public`() {
        assertEquals(AuthenticationRule.Access.PERMIT_ALL, policy.resolveAccess(HttpMethod.GET, "/api/v3/ari-pick"))
    }

    @Test
    fun `ari pick detail path is public`() {
        assertEquals(AuthenticationRule.Access.PERMIT_ALL, policy.resolveAccess(HttpMethod.GET, "/api/v3/ari-pick/1"))
    }

    @Test
    fun `ari pick stats path is public`() {
        assertEquals(AuthenticationRule.Access.PERMIT_ALL, policy.resolveAccess(HttpMethod.GET, "/api/v3/ari-pick/stats"))
    }

    @Test
    fun `ari pick foods search path is public`() {
        assertEquals(AuthenticationRule.Access.PERMIT_ALL, policy.resolveAccess(HttpMethod.GET, "/api/v3/ari-pick/foods"))
    }

    @Test
    fun `ari pick creation requires authentication`() {
        assertEquals(AuthenticationRule.Access.AUTHENTICATED, policy.resolveAccess(HttpMethod.POST, "/api/v3/ari-pick"))
    }

    @Test
    fun `ari pick user delete requires authentication`() {
        assertEquals(AuthenticationRule.Access.AUTHENTICATED, policy.resolveAccess(HttpMethod.DELETE, "/api/v3/ari-pick/1"))
    }

    @Test
    fun `ari pick like requires authentication`() {
        assertEquals(AuthenticationRule.Access.AUTHENTICATED, policy.resolveAccess(HttpMethod.POST, "/api/v3/ari-pick/1/like"))
    }

    @Test
    fun `ari pick approve requires admin`() {
        assertEquals(AuthenticationRule.Access.ADMIN_ONLY, policy.resolveAccess(HttpMethod.PATCH, "/api/v3/ari-pick/1/approve"))
    }

    @Test
    fun `ari pick reject requires admin`() {
        assertEquals(AuthenticationRule.Access.ADMIN_ONLY, policy.resolveAccess(HttpMethod.PATCH, "/api/v3/ari-pick/1/reject"))
    }

    @Test
    fun `ari pick pending requires admin`() {
        assertEquals(AuthenticationRule.Access.ADMIN_ONLY, policy.resolveAccess(HttpMethod.PATCH, "/api/v3/ari-pick/1/pending"))
    }

    @Test
    fun `ari pick admin delete requires admin`() {
        assertEquals(AuthenticationRule.Access.ADMIN_ONLY, policy.resolveAccess(HttpMethod.DELETE, "/api/v3/ari-pick/1/admin"))
    }

    @Test
    fun `ari pick blocked keywords list requires admin`() {
        assertEquals(
            AuthenticationRule.Access.ADMIN_ONLY,
            policy.resolveAccess(HttpMethod.GET, "/api/v3/ari-pick/blocked-keywords"),
        )
    }

    @Test
    fun `ari pick blocked keywords create requires admin`() {
        assertEquals(
            AuthenticationRule.Access.ADMIN_ONLY,
            policy.resolveAccess(HttpMethod.POST, "/api/v3/ari-pick/blocked-keywords"),
        )
    }

    @Test
    fun `ari pick blocked keywords delete requires admin`() {
        assertEquals(
            AuthenticationRule.Access.ADMIN_ONLY,
            policy.resolveAccess(HttpMethod.DELETE, "/api/v3/ari-pick/blocked-keywords/1"),
        )
    }

    @Test
    fun `contribution management requires admin while self service requires authentication`() {
        for (kind in listOf("deposit", "withdrawal")) {
            val path = "/api/v3/contributions/$kind-requests"
            assertEquals(AuthenticationRule.Access.ADMIN_ONLY, policy.resolveAccess(HttpMethod.GET, path))
            for (action in listOf("approve", "reject")) {
                assertEquals(
                    AuthenticationRule.Access.ADMIN_ONLY,
                    policy.resolveAccess(HttpMethod.PATCH, "$path/1/$action"),
                )
            }
            assertEquals(AuthenticationRule.Access.AUTHENTICATED, policy.resolveAccess(HttpMethod.POST, path))
            assertEquals(AuthenticationRule.Access.AUTHENTICATED, policy.resolveAccess(HttpMethod.GET, "$path/my"))
        }
        assertEquals(
            AuthenticationRule.Access.AUTHENTICATED,
            policy.resolveAccess(HttpMethod.GET, "/api/v3/contributions/account/my"),
        )
    }
}
