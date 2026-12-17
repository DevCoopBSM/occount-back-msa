package devcoop.occount.order.api.order

import devcoop.occount.core.common.auth.AdminReceiptProof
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
import java.util.Base64

@RestController
class AdminReceiptController(
    private val getReceiptQueryService: GetReceiptQueryService,
    @Value("\${jwt.secret-key}") jwtSecretKey: String,
) {
    private val adminReceiptProof = AdminReceiptProof(Base64.getDecoder().decode(jwtSecretKey))

    @GetMapping("/orders/admin/{orderId}/receipt")
    fun getAdminReceipt(
        @PathVariable orderId: Long,
        @AuthUser principal: AuthPrincipal,
        request: HttpServletRequest,
    ): ResponseEntity<ReceiptResponse> {
        val proof = request.getHeaders(AuthHeaders.ADMIN_RECEIPT_PROOF).asSequence().singleOrNull()
        if (!adminReceiptProof.valid(proof, principal.userId, orderId)) throw OrderAccessDeniedException()
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(getReceiptQueryService.getAdminReceipt(orderId))
    }
}
