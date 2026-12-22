package devcoop.occount.gateway.api.presentation

import org.springframework.cloud.gateway.filter.GatewayFilter
import org.springframework.cloud.gateway.filter.NettyWriteResponseFilter
import org.springframework.cloud.gateway.filter.OrderedGatewayFilter
import org.springframework.cloud.gateway.filter.factory.AbstractGatewayFilterFactory
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import reactor.core.publisher.Mono
import java.util.concurrent.Semaphore

@Component
class WalletAdminBatchAdmissionGatewayFilterFactory : AbstractGatewayFilterFactory<Any>() {
    // Keep these slow POSTs well below the shared 100-connection payment pool.
    private val permits = Semaphore(16)

    override fun apply(config: Any): GatewayFilter = OrderedGatewayFilter(
        GatewayFilter { exchange, chain ->
            Mono.using(
                { permits.tryAcquire() },
                { admitted ->
                    if (admitted) {
                        chain.filter(exchange)
                    } else {
                        exchange.response.statusCode = HttpStatus.SERVICE_UNAVAILABLE
                        exchange.response.headers.contentType = MediaType.APPLICATION_JSON
                        val body = exchange.response.bufferFactory().wrap(BUSY_RESPONSE)
                        exchange.response.writeWith(Mono.just(body))
                    }
                },
                { admitted -> if (admitted) permits.release() },
            )
        },
        // Hold admission through the upstream response body, not just until headers arrive.
        NettyWriteResponseFilter.WRITE_RESPONSE_FILTER_ORDER - 1,
    )

    private companion object {
        val BUSY_RESPONSE = """{"code":"WALLET_BATCH_BUSY"}""".encodeToByteArray()
    }
}
