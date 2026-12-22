package devcoop.occount.order.api.order

import devcoop.occount.core.common.auth.AdminGrantScope
import devcoop.occount.core.common.auth.AdminGrantVerifier
import devcoop.occount.core.common.auth.AuthHeaders
import devcoop.occount.core.common.auth.AuthPrincipal
import devcoop.occount.core.common.auth.AuthUser
import devcoop.occount.order.application.exception.OrderAccessDeniedException
import devcoop.occount.order.application.query.receipt.GetReceiptQueryService
import devcoop.occount.order.application.query.receipt.ReceiptResponse
import jakarta.servlet.http.HttpServletRequest
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.CacheControl
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController

@RestController
class AdminReceiptController(
    private val getReceiptQueryService: GetReceiptQueryService,
    @Value("\${ADMIN_GRANT_PUBLIC_KEY:}") adminGrantPublicKey: String,
) {
    private val grantVerifier = AdminGrantVerifier.fromBase64(adminGrantPublicKey)

    @GetMapping("/orders/admin/{orderId}/receipt")
    fun getAdminReceipt(
        @PathVariable orderId: Long,
        @AuthUser principal: AuthPrincipal,
        request: HttpServletRequest,
    ): ResponseEntity<ReceiptResponse> {
        val proof = request.getHeaders(AuthHeaders.ADMIN_GRANT).asSequence().singleOrNull()
        if (!grantVerifier.valid(proof, request.method, AdminGrantScope.ORDER_RECEIPT, principal.userId, orderId.toString())) {
            throw OrderAccessDeniedException()
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(getReceiptQueryService.getAdminReceipt(orderId))
    }
}
