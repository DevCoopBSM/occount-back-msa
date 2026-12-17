package devcoop.occount.order.application.query.receipt

import devcoop.occount.order.application.exception.OrderAccessDeniedException
import devcoop.occount.order.application.exception.OrderNotFoundException
import devcoop.occount.order.application.exception.OrderReceiptNotAvailableException
import devcoop.occount.order.application.output.OrderRepository
import devcoop.occount.order.application.support.ReceiptResponseMapper
import devcoop.occount.order.domain.order.OrderAggregate
import devcoop.occount.order.domain.order.OrderStatus
import org.springframework.stereotype.Service

@Service
class GetReceiptQueryService(
    private val orderRepository: OrderRepository,
    private val receiptResponseMapper: ReceiptResponseMapper,
) {
    fun getReceipt(orderId: Long, userId: Long): ReceiptResponse {
        val order = findOrder(orderId)
        if (order.userId != userId) throw OrderAccessDeniedException()
        return receiptFor(order)
    }

    fun getAdminReceipt(orderId: Long): ReceiptResponse = receiptFor(findOrder(orderId))

    private fun findOrder(orderId: Long): OrderAggregate =
        orderRepository.findById(orderId) ?: throw OrderNotFoundException()

    private fun receiptFor(order: OrderAggregate): ReceiptResponse {
        if (order.status != OrderStatus.COMPLETED || order.lines.isEmpty()) {
            throw OrderReceiptNotAvailableException()
        }
        return receiptResponseMapper.toResponse(order, resolvePaymentType(order))
    }

    private fun resolvePaymentType(order: OrderAggregate): ReceiptPaymentType {
        val pointsUsed = order.paymentResult.pointsUsed
        val cardAmount = order.paymentResult.cardAmount
        return when {
            pointsUsed > 0 && cardAmount > 0 -> ReceiptPaymentType.MIXED
            pointsUsed > 0 && cardAmount == 0 -> ReceiptPaymentType.POINT
            pointsUsed == 0 && cardAmount > 0 -> ReceiptPaymentType.CARD
            else -> throw OrderReceiptNotAvailableException()
        }
    }
}
