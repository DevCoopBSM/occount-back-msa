package devcoop.occount.gateway.api.presentation

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean
import org.springframework.beans.factory.support.DefaultListableBeanFactory
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.webflux.autoconfigure.WebFluxProperties
import org.springframework.cloud.gateway.config.GatewayProperties
import org.springframework.cloud.gateway.config.GlobalCorsProperties
import org.springframework.cloud.gateway.config.HttpClientProperties
import org.springframework.cloud.gateway.config.PropertiesRouteDefinitionLocator
import org.springframework.cloud.gateway.filter.GatewayFilterChain
import org.springframework.cloud.gateway.filter.GlobalFilter
import org.springframework.cloud.gateway.filter.NettyWriteResponseFilter
import org.springframework.cloud.gateway.handler.FilteringWebHandler
import org.springframework.cloud.gateway.handler.RoutePredicateHandlerMapping
import org.springframework.cloud.gateway.handler.predicate.MethodRoutePredicateFactory
import org.springframework.cloud.gateway.handler.predicate.PathRoutePredicateFactory
import org.springframework.cloud.gateway.route.Route
import org.springframework.cloud.gateway.route.RouteDefinitionRouteLocator
import org.springframework.cloud.gateway.support.ConfigurationService
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR
import org.springframework.core.Ordered
import org.springframework.core.convert.ConversionService
import org.springframework.core.env.MapPropertySource
import org.springframework.core.env.PropertiesPropertySource
import org.springframework.core.env.StandardEnvironment
import org.springframework.core.io.ClassPathResource
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.mock.http.server.reactive.MockServerHttpRequest
import org.springframework.mock.web.server.MockServerWebExchange
import org.springframework.validation.Validator
import org.springframework.web.server.ServerWebExchange
import reactor.core.publisher.Mono
import reactor.core.publisher.Sinks
import java.time.Duration
import java.util.concurrent.TimeUnit

class WalletAdminBatchAdmissionTest {
    @Test
    fun `slow wallet posts share the cap while ordinary wallet routes stay available`() {
        val environment = StandardEnvironment()
        val yaml = YamlPropertiesFactoryBean().apply { setResources(ClassPathResource("application.yaml")) }
        environment.propertySources.addFirst(PropertiesPropertySource("gateway-yaml", requireNotNull(yaml.getObject())))
        val upstreams: Map<String, Any> = listOf("MEMBER", "ITEM", "SUGGESTION", "ORDER", "PAYMENT", "INQUIRY")
            .associate { "${it}_API_URL" to "http://localhost" }
        environment.propertySources.addFirst(MapPropertySource("test-upstreams", upstreams))
        val binder = Binder.get(environment)
        val properties = binder.bind(GatewayProperties.PREFIX, GatewayProperties::class.java).get()
        val client = binder.bind("${GatewayProperties.PREFIX}.httpclient", HttpClientProperties::class.java).get()
        assertEquals(100, client.pool.maxConnections)
        assertEquals(Duration.ofSeconds(5), client.responseTimeout)

        val beans = DefaultListableBeanFactory()
        val routes = RouteDefinitionRouteLocator(
            PropertiesRouteDefinitionLocator(properties),
            listOf(MethodRoutePredicateFactory(), PathRoutePredicateFactory(WebFluxProperties())),
            listOf(WalletAdminBatchAdmissionGatewayFilterFactory()),
            properties,
            ConfigurationService(
                beans,
                beans.getBeanProvider(ConversionService::class.java),
                beans.getBeanProvider(Validator::class.java),
            ),
        )
        val slowResponse = Sinks.empty<Void>()
        val forwarded = mutableListOf<ServerWebExchange>()
        val downstream = GlobalFilter { exchange, _ ->
            forwarded += exchange
            exchange.response.statusCode = HttpStatus.OK
            Mono.empty()
        }
        val responseWriter = object : GlobalFilter, Ordered {
            override fun getOrder(): Int = NettyWriteResponseFilter.WRITE_RESPONSE_FILTER_ORDER

            override fun filter(exchange: ServerWebExchange, chain: GatewayFilterChain): Mono<Void> =
                chain.filter(exchange).then(Mono.defer {
                    val selected = exchange.getRequiredAttribute<Route>(GATEWAY_ROUTE_ATTR)
                    if (selected.id == "wallet-admin-batch") slowResponse.asMono()
                    else exchange.response.setComplete()
                })
        }
        val handler = FilteringWebHandler(listOf(responseWriter, downstream), false)
        val mapping = RoutePredicateHandlerMapping(handler, routes, GlobalCorsProperties(), environment)
        fun route(exchange: MockServerWebExchange): Mono<Void> = mapping.getHandler(exchange)
            .flatMap { (it as FilteringWebHandler).handle(exchange) }

        val held = (1..16).map { request(HttpMethod.POST, "/admin/charge", UNKEYED_BODY) }
        val responses = held.map { route(it).toFuture() }
        try {
            assertEquals(16, forwarded.size)
            for (exchange in held) {
                val selected = exchange.getRequiredAttribute<Route>(GATEWAY_ROUTE_ATTR)
                assertEquals("wallet-admin-batch", selected.id)
                assertEquals("60000", selected.metadata["response-timeout"].toString())
            }

            for ((path, body) in listOf(
                "/admin/charge" to UNKEYED_BODY,
                "/admin/deduct" to UNKEYED_BODY,
                "/admin/charge" to OPERATION_KEY_BODY,
                "/admin/deduct" to OPERATION_KEY_BODY,
                "/admin/batches/$OPERATION_KEY/retry" to null,
            )) {
                val rejected = request(HttpMethod.POST, path, body)
                route(rejected).block(WAIT)
                assertEquals(HttpStatus.SERVICE_UNAVAILABLE, rejected.response.statusCode, path)
                assertEquals("""{"code":"WALLET_BATCH_BUSY"}""", rejected.response.bodyAsString.block(WAIT))
                assertNull(rejected.response.headers.getFirst(HttpHeaders.RETRY_AFTER))
                val selected = rejected.getRequiredAttribute<Route>(GATEWAY_ROUTE_ATTR)
                assertEquals("60000", selected.metadata["response-timeout"].toString(), path)
            }
            assertEquals(16, forwarded.size)

            val ordinaryRequests = listOf("/balance", "/admin/charges", "/admin/batches", "/admin/charge")
                .map { request(HttpMethod.GET, it) } + request(HttpMethod.POST, "/admin/teams/42/rewards")
            for (ordinary in ordinaryRequests) {
                route(ordinary).block(WAIT)
                assertEquals(HttpStatus.OK, ordinary.response.statusCode, ordinary.request.path.value())
                val selected = ordinary.getRequiredAttribute<Route>(GATEWAY_ROUTE_ATTR)
                assertEquals("wallet-api", selected.id)
                assertTrue("response-timeout" !in selected.metadata)
            }
            assertEquals(16 + ordinaryRequests.size, forwarded.size)
            slowResponse.emitEmpty(Sinks.EmitFailureHandler.FAIL_FAST)
            responses.forEach { it.get(5, TimeUnit.SECONDS) }
            val retry = request(HttpMethod.POST, "/admin/batches/$OPERATION_KEY/retry")
            route(retry).block(WAIT)
            assertEquals(HttpStatus.OK, retry.response.statusCode)
        } finally {
            responses.forEach { it.cancel(true) }
        }
    }

    @Test
    fun `permits are not taken until subscription and return after completion error or cancellation`() {
        val filter = WalletAdminBatchAdmissionGatewayFilterFactory().apply(Any())
        val pending = filter.filter(request(HttpMethod.POST, "/admin/charge")) { error("not subscribed") }
        val held = (1..16).map { Sinks.empty<Void>() }
        val leases = held.map { done ->
            filter.filter(request(HttpMethod.POST, "/admin/charge")) { done.asMono() }.subscribe()
        }
        fun assertFull() {
            val request = request(HttpMethod.POST, "/admin/deduct")
            filter.filter(request) { error("must not forward") }.block(WAIT)
            assertEquals(HttpStatus.SERVICE_UNAVAILABLE, request.response.statusCode)
        }
        val failure = IllegalStateException("downstream failure")
        try {
            assertFull()
            held[0].emitEmpty(Sinks.EmitFailureHandler.FAIL_FAST)
            assertSame(failure, assertThrows(IllegalStateException::class.java) {
                filter.filter(request(HttpMethod.POST, "/admin/deduct")) { Mono.error(failure) }.block(WAIT)
            })
            assertSame(failure, assertThrows(IllegalStateException::class.java) {
                filter.filter(request(HttpMethod.POST, "/admin/deduct")) { throw failure }.block(WAIT)
            })
            val replacement = filter.filter(request(HttpMethod.POST, "/admin/deduct")) { Mono.never() }.subscribe()
            try {
                assertFull()
            } finally {
                replacement.dispose()
            }
            val afterCancel = request(HttpMethod.POST, "/admin/deduct")
            filter.filter(afterCancel) { Mono.empty() }.block(WAIT)
            assertNull(afterCancel.response.statusCode)
        } finally {
            leases.forEach { it.dispose() }
        }
        assertThrows(IllegalStateException::class.java) { pending.block(WAIT) }
    }

    private fun request(method: HttpMethod, path: String, body: String? = null): MockServerWebExchange {
        val builder = MockServerHttpRequest.method(method, "/api/v3/wallet$path")
        return MockServerWebExchange.from(if (body == null) builder.build() else builder.body(body))
    }

    private companion object {
        val WAIT: Duration = Duration.ofSeconds(5)
        const val OPERATION_KEY = "7a53634e-67d6-45da-83d6-9b646cadcbee"
        const val OPERATION_KEY_BODY = """{"operation_key":"$OPERATION_KEY","user_ids":[1],"amount":1000,"reason":"test"}"""
        const val UNKEYED_BODY = """{"user_ids":[1],"amount":1000,"reason":"test"}"""
    }
}
