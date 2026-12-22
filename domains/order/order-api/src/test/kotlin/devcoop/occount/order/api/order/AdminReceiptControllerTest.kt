package devcoop.occount.order.api.order

import devcoop.occount.core.common.auth.AdminGrantScope
import devcoop.occount.core.common.auth.AdminGrantSigner
import devcoop.occount.core.common.auth.AuthHeaders
import devcoop.occount.order.api.support.ApiAdviceHandler
import devcoop.occount.order.api.support.FakeOrderRepository
import devcoop.occount.order.api.support.orderFixture
import devcoop.occount.order.application.output.OrderRepository
import devcoop.occount.order.application.query.receipt.GetReceiptQueryService
import devcoop.occount.order.application.support.ReceiptResponseMapper
import devcoop.occount.order.domain.order.OrderLine
import devcoop.occount.order.domain.order.OrderPaymentResult
import devcoop.occount.order.domain.order.OrderStatus
import devcoop.occount.web.auth.AuthPrincipalArgumentResolver
import org.junit.jupiter.api.Test
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import tools.jackson.databind.PropertyNamingStrategies
import tools.jackson.module.kotlin.jacksonMapperBuilder
import java.security.KeyPairGenerator
import java.util.Base64

class AdminReceiptControllerTest {
    private val keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    private val signer = AdminGrantSigner(keys.private)
    private val completed = orderFixture(
        userId = 8,
        status = OrderStatus.COMPLETED,
        lines = listOf(OrderLine(101, "Americano", 2000, 2, 4000)),
        paymentResult = OrderPaymentResult(cardAmount = 4000, approvalNumber = "ap-1"),
    )
    private val repository = FakeOrderRepository(listOf(
        completed,
        completed.copy(orderId = 2, userId = null),
        completed.copy(orderId = 3, status = OrderStatus.PROCESSING),
    ))
    private fun mvc(
        publicKey: String = Base64.getEncoder().encodeToString(keys.public.encoded),
        orderRepository: OrderRepository = repository,
    ) = MockMvcBuilders
        .standaloneSetup(AdminReceiptController(GetReceiptQueryService(orderRepository, ReceiptResponseMapper()), publicKey))
        .setControllerAdvice(ApiAdviceHandler())
        .setCustomArgumentResolvers(AuthPrincipalArgumentResolver())
        .setMessageConverters(JacksonJsonHttpMessageConverter(
            jacksonMapperBuilder().propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE).build(),
        ))
        .build()

    private val mvc = mvc()

    @Test
    fun `admin reads other members and guest receipts with the same wire contract`() {
        for (id in 1L..2L) {
            mvc.perform(authorized(id))
                .andExpect(status().isOk)
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.order_id").value(id.toInt()))
                .andExpect(jsonPath("$.order_status").value("COMPLETED"))
                .andExpect(jsonPath("$.items[0].item_name").value("Americano"))
                .andExpect(jsonPath("$.payment.type").value("CARD"))
                .andExpect(jsonPath("$.payment.approval_number").value("ap-1"))
                .andExpect(jsonPath("$.payment.total_amount").value(4000))
                .andExpect(jsonPath("$.user_id").doesNotExist())
        }
    }

    @Test
    fun `old gateway identity and client role headers do not grant admin access`() {
        mvc.perform(get("/orders/admin/1/receipt").header(AuthHeaders.ADMIN_GRANT, grant(7, 1)))
            .andExpect(status().isUnauthorized)
        for (id in listOf(1L, 99L)) {
            val request = get("/orders/admin/$id/receipt")
                .header(AuthHeaders.AUTHENTICATED_USER_ID, "7")
                .header("X-Authenticated-User-Role", "ROLE_ADMIN")
                .header("X-Authenticated-Token-Type", "ACCESS_TOKEN")
            mvc.perform(request).andExpect(status().isForbidden)
            for (invalid in listOf("fake", grant(8, id), grant(7, 2))) {
                mvc.perform(get("/orders/admin/$id/receipt")
                    .header(AuthHeaders.AUTHENTICATED_USER_ID, "7")
                    .header(AuthHeaders.ADMIN_GRANT, invalid))
                    .andExpect(status().isForbidden)
            }
        }
    }

    @Test
    fun `disabled verifier duplicate grants and HEAD requests deny before receipt lookup`() {
        val noLookup = object : OrderRepository by repository {
            override fun findById(orderId: Long) = error("denied receipt must not look up an order")
        }
        for (key in listOf("", "invalid")) {
            mvc(key, noLookup).perform(authorized(99)).andExpect(status().isForbidden)
        }
        mvc(orderRepository = noLookup).perform(authorized(1).header(AuthHeaders.ADMIN_GRANT, grant(7, 1)))
            .andExpect(status().isForbidden)
        mvc(orderRepository = noLookup).perform(head("/orders/admin/1/receipt")
            .header(AuthHeaders.AUTHENTICATED_USER_ID, "7")
            .header(AuthHeaders.ADMIN_GRANT, grant(7, 1)))
            .andExpect(status().isForbidden)
    }

    @Test
    fun `authorized requests preserve availability and not found errors`() {
        mvc.perform(authorized(3)).andExpect(status().isConflict)
        mvc.perform(authorized(99)).andExpect(status().isNotFound)
    }

    private fun authorized(id: Long) = get("/orders/admin/$id/receipt")
        .header(AuthHeaders.AUTHENTICATED_USER_ID, "7")
        .header(AuthHeaders.ADMIN_GRANT, grant(7, id))

    private fun grant(userId: Long, id: Long) = requireNotNull(signer.issue(AdminGrantScope.ORDER_RECEIPT, userId, id.toString()))
}
