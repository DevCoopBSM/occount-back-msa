package devcoop.occount.order.api.order

import devcoop.occount.core.common.auth.AuthHeaders
import devcoop.occount.core.common.auth.AuthPrincipal
import devcoop.occount.core.common.auth.AuthUser
import devcoop.occount.order.api.sse.OrderSseRegistry
import devcoop.occount.order.application.exception.OrderAccessDeniedException
import devcoop.occount.order.application.query.OrderQueryService
import devcoop.occount.order.application.query.SalesRankingQueryService
import devcoop.occount.order.application.shared.OrderHistoryListResponse
import devcoop.occount.order.application.shared.OrderRequest
import devcoop.occount.order.application.shared.OrderResponse
import devcoop.occount.order.application.query.receipt.GetReceiptQueryService
import devcoop.occount.order.application.query.receipt.ReceiptResponse
import devcoop.occount.order.application.shared.SalesRankingResponse
import devcoop.occount.order.application.usecase.order.cancel.CancelOrderUseCase
import devcoop.occount.order.application.usecase.order.create.CreateOrderUseCase
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import org.springframework.data.web.PageableDefault
import org.springframework.http.CacheControl
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter

@RestController
@RequestMapping("/orders")
class OrderController(
    private val createOrderUseCase: CreateOrderUseCase,
    private val cancelOrderUseCase: CancelOrderUseCase,
    private val orderQueryService: OrderQueryService,
    private val getReceiptQueryService: GetReceiptQueryService,
    private val salesRankingQueryService: SalesRankingQueryService,
    private val orderSseRegistry: OrderSseRegistry,
) {
    companion object {
        private const val ORDER_TOKEN_HEADER = "X-Order-Token"
        private const val MAX_PAGE_SIZE = 100
        private val ALLOWED_SORT_FIELDS = setOf("orderId", "createdAt")
        private val DEFAULT_SORT = Sort.by(Sort.Direction.DESC, "orderId")
    }

    @GetMapping
    fun getMyOrders(
        @AuthUser principal: AuthPrincipal,
        @PageableDefault(size = 10, sort = ["orderId"], direction = Sort.Direction.DESC) pageable: Pageable,
    ): ResponseEntity<OrderHistoryListResponse> {
        val response = orderQueryService.getMyOrders(principal.userId, sanitizePageable(pageable))
        return ResponseEntity.ok(response)
    }

    private fun sanitizePageable(pageable: Pageable): Pageable {
        val cappedSize = minOf(pageable.pageSize, MAX_PAGE_SIZE)
        val filteredOrders = pageable.sort.filter { it.property in ALLOWED_SORT_FIELDS }.toList()
        val sanitizedSort = if (filteredOrders.isEmpty()) DEFAULT_SORT else Sort.by(filteredOrders)
        return PageRequest.of(pageable.pageNumber, cappedSize, sanitizedSort)
    }

    @PostMapping
    fun createOrder(
        @RequestBody orderRequest: OrderRequest,
        @RequestHeader(value = AuthHeaders.KIOSK_ID, required = true) kioskId: String,
        @RequestHeader(value = AuthHeaders.AUTHENTICATED_USER_ID, required = false) userIdHeader: String?,
    ): ResponseEntity<OrderResponse> {
        val userId = userIdHeader?.toLongOrNull()
        val response = createOrderUseCase.placeOrder(orderRequest, userId, kioskId)
        return ResponseEntity.status(HttpStatus.ACCEPTED).cacheControl(CacheControl.noStore()).body(response)
    }

    @GetMapping("/{orderId}")
    fun getOrder(
        @PathVariable orderId: Long,
        @RequestHeader(value = AuthHeaders.AUTHENTICATED_USER_ID, required = false) userIdHeader: String?,
        @RequestHeader(value = ORDER_TOKEN_HEADER, required = false) guestOrderToken: String?,
    ): ResponseEntity<OrderResponse> {
        val response = orderQueryService.getOrder(orderId, parseOptionalUserId(userIdHeader), guestOrderToken)
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response)
    }

    @GetMapping("/{orderId}/receipt")
    fun getReceipt(
        @PathVariable orderId: Long,
        @AuthUser principal: AuthPrincipal,
    ): ResponseEntity<ReceiptResponse> {
        val response = getReceiptQueryService.getReceipt(orderId, principal.userId)
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response)
    }

    @GetMapping("/statistics/sales-ranking")
    fun getSalesRanking(
        @RequestParam(required = false) period: String?,
        @RequestParam(required = false) type: String?,
        @RequestParam(defaultValue = "10") limit: String,
        @RequestParam(required = false) date: String?,
    ): ResponseEntity<SalesRankingResponse> {
        val response = salesRankingQueryService.getSalesRanking(
            period = period,
            type = type,
            limit = limit,
            date = date,
        )
        return ResponseEntity.ok(response)
    }

    @GetMapping("/{orderId}/stream", produces = [MediaType.TEXT_EVENT_STREAM_VALUE])
    fun streamOrder(
        @PathVariable orderId: Long,
        @RequestHeader(value = AuthHeaders.AUTHENTICATED_USER_ID, required = false) userIdHeader: String?,
        @RequestHeader(value = ORDER_TOKEN_HEADER, required = false) guestOrderToken: String?,
    ): SseEmitter {
        val userId = parseOptionalUserId(userIdHeader)
        orderQueryService.validateOrderAccess(orderId, userId, guestOrderToken)
        // Read the current status after registration so no concurrent update is missed.
        return orderSseRegistry.register(orderId) {
            orderQueryService.getOrderStreamEvent(orderId, userId, guestOrderToken)
        }
    }

    @PostMapping("/{orderId}/cancel")
    fun cancelOrder(
        @PathVariable orderId: Long,
        @RequestHeader(value = AuthHeaders.KIOSK_ID, defaultValue = "1") kioskId: String,
        @RequestHeader(value = AuthHeaders.AUTHENTICATED_USER_ID, required = false) userIdHeader: String?,
        @RequestHeader(value = ORDER_TOKEN_HEADER, required = false) guestOrderToken: String?,
    ): ResponseEntity<OrderResponse> {
        val response = cancelOrderUseCase.cancel(orderId, kioskId, parseOptionalUserId(userIdHeader), guestOrderToken)
        return ResponseEntity.ok(response)
    }

    private fun parseOptionalUserId(userIdHeader: String?): Long? =
        userIdHeader?.let { it.toLongOrNull() ?: throw OrderAccessDeniedException() }
}
