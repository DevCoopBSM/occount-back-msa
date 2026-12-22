package devcoop.occount.payment.api.wallet

import devcoop.occount.core.common.auth.AdminGrantScope
import devcoop.occount.core.common.auth.AdminGrantSigner
import devcoop.occount.core.common.auth.AuthHeaders
import devcoop.occount.payment.api.support.ApiAdviceHandler
import devcoop.occount.payment.application.exception.AdminWalletKeyConflictException
import devcoop.occount.payment.application.output.AdminWalletBatch
import devcoop.occount.payment.application.output.AdminWalletBatchRepository
import devcoop.occount.payment.application.output.AdminWalletBatchHistoryRepository
import devcoop.occount.payment.application.output.AdminWalletBatchPage
import devcoop.occount.payment.application.output.AdminWalletBatchSnapshot
import devcoop.occount.payment.application.output.ChargeLogRepository
import devcoop.occount.payment.application.output.WalletRepository
import devcoop.occount.payment.application.query.chargelog.AdminChargeLogQueryService
import devcoop.occount.payment.application.query.wallet.AdminWalletQueryService
import devcoop.occount.payment.application.usecase.wallet.AdminWalletBatchHistoryService
import devcoop.occount.payment.application.usecase.wallet.admincharge.AdminChargeWalletUseCase
import devcoop.occount.payment.application.usecase.wallet.admincharge.WalletChargeProcessor
import devcoop.occount.payment.application.usecase.wallet.admindeduct.AdminDeductWalletUseCase
import devcoop.occount.payment.application.usecase.wallet.admindeduct.WalletDeductProcessor
import devcoop.occount.core.common.auth.AuthPrincipal
import devcoop.occount.web.auth.AuthPrincipalArgumentResolver
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import devcoop.occount.payment.domain.wallet.ChargeLog
import devcoop.occount.payment.domain.wallet.ChargeReason
import devcoop.occount.payment.domain.wallet.PointTransaction
import devcoop.occount.payment.domain.wallet.Wallet
import org.junit.jupiter.api.Test
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.data.web.PageableHandlerMethodArgumentResolver
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.security.KeyPairGenerator
import java.util.Base64
import java.time.LocalDateTime
import java.time.Instant
import java.util.UUID
import tools.jackson.databind.PropertyNamingStrategies
import tools.jackson.module.kotlin.jacksonMapperBuilder

class AdminWalletControllerTest {
    private val grantKeys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    private val signer = AdminGrantSigner(grantKeys.private)

    private fun mockMvc(controller: AdminWalletController, admin: AuthPrincipal = ADMIN): MockMvc {
        val objectMapper = jacksonMapperBuilder()
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
            .build()
        val builder = MockMvcBuilders.standaloneSetup(controller)
        builder.defaultRequest<org.springframework.test.web.servlet.setup.StandaloneMockMvcBuilder>(
            get("/").header(AuthHeaders.AUTHENTICATED_USER_ID, admin.userId.toString()),
        )
        return builder
            .setControllerAdvice(ApiAdviceHandler())
            .setCustomArgumentResolvers(PageableHandlerMethodArgumentResolver(), AuthPrincipalArgumentResolver())
            .setMessageConverters(JacksonJsonHttpMessageConverter(objectMapper))
            .build()
    }

    private fun controller(
        logs: List<ChargeLog> = emptyList(),
        wallets: List<Wallet> = emptyList(),
        publicKey: String = Base64.getEncoder().encodeToString(grantKeys.public.encoded),
        allowHistoryCalls: Boolean = true,
    ): AdminWalletController {
        val chargeLogRepository = FakeChargeLogRepository(logs)
        val walletRepository = InMemoryWalletRepository(wallets)
        val hashes = mutableMapOf<Pair<Long, UUID>, ByteArray>()
        val successes = mutableSetOf<Triple<Long, UUID, Long>>()
        val snapshots = mutableMapOf<Pair<Long, UUID>, AdminWalletBatchSnapshot>()
        val batches = AdminWalletBatchRepository { admin, key, hash, payload ->
            val ownerKey = admin to key
            if (!hashes.getOrPut(ownerKey) { hash }.contentEquals(hash)) throw AdminWalletKeyConflictException()
            snapshots.putIfAbsent(ownerKey, AdminWalletBatchSnapshot(key, payload, Instant.EPOCH, false, emptyList()))
            AdminWalletBatch(onComplete = { snapshots[ownerKey] = snapshots.getValue(ownerKey).copy(completed = true) }) { user ->
                // This MVC fixture has no transaction manager; record only claims that can commit.
                if (walletRepository.findByUserId(user) == null) {
                    throw devcoop.occount.payment.application.exception.WalletNotFoundException()
                }
                successes.add(Triple(admin, key, user))
            }
        }
        val history = object : AdminWalletBatchHistoryRepository {
            override fun list(adminId: Long, offset: Long, size: Int): AdminWalletBatchPage {
                check(allowHistoryCalls) { "denied list must not query history" }
                val keys = snapshots.keys.filter { it.first == adminId }
                val page = keys.drop(offset.toInt()).take(size).mapNotNull { find(it.first, it.second) }
                return AdminWalletBatchPage(page, keys.size.toLong())
            }

            override fun find(adminId: Long, key: UUID): AdminWalletBatchSnapshot? {
                check(allowHistoryCalls) { "denied retry must not query history" }
                return snapshots[adminId to key]?.copy(
                    successfulUserIds = successes.filter { it.first == adminId && it.second == key }.map { it.third },
                )
            }
        }
        val useCase = AdminChargeWalletUseCase(
            WalletChargeProcessor(walletRepository, chargeLogRepository),
            batches,
        )
        val deductUseCase = AdminDeductWalletUseCase(WalletDeductProcessor(walletRepository, chargeLogRepository), batches)
        return AdminWalletController(
            useCase,
            AdminChargeLogQueryService(chargeLogRepository),
            deductUseCase,
            AdminWalletQueryService(walletRepository),
            AdminWalletBatchHistoryService(history, useCase, deductUseCase),
            publicKey,
        )
    }

    private fun chargeLog(chargeId: Long, chargedBy: Long? = 99L): ChargeLog = ChargeLog(
        chargeId = chargeId,
        userId = 1L,
        chargeDate = LocalDateTime.of(2026, 6, 11, 9, 0),
        pointTransaction = PointTransaction(beforePoint = 0, changeAmount = 1000, afterPoint = 1000),
        chargeReason = ChargeReason.ADMIN,
        detailReason = "보상",
        chargedBy = chargedBy,
    )

    @Test
    fun `findChargeHistory returns 200 with snake_case paging meta`() {
        val logs = (1L..25L).map { chargeLog(chargeId = it) }
        val mockMvc = mockMvc(controller(logs))

        mockMvc.perform(get("/wallet/admin/charges").param("page", "0").param("size", "10"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.charges.length()").value(10))
            .andExpect(jsonPath("$.total_count").value(25))
            .andExpect(jsonPath("$.total_pages").value(3))
            .andExpect(jsonPath("$.current_page").value(0))
            .andExpect(jsonPath("$.page_size").value(10))
            .andExpect(jsonPath("$.charges[0].charge_id").exists())
            .andExpect(jsonPath("$.charges[0].charged_by").value(99))
            .andExpect(jsonPath("$.charges[0].charge_date").exists())
            .andExpect(jsonPath("$.charges[0].before_point").value(0))
            .andExpect(jsonPath("$.charges[0].change_amount").value(1000))
            .andExpect(jsonPath("$.charges[0].after_point").value(1000))
    }

    @Test
    fun `findChargeHistory defaults to latest first and size 10`() {
        val logs = (1L..3L).map { chargeLog(chargeId = it) }
        val mockMvc = mockMvc(controller(logs))

        mockMvc.perform(get("/wallet/admin/charges"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.page_size").value(10))
            .andExpect(jsonPath("$.charges[0].charge_id").value(3))
            .andExpect(jsonPath("$.charges[2].charge_id").value(1))
    }

    @Test
    fun `findChargeHistory caps page size at 100`() {
        val logs = (1L..5L).map { chargeLog(chargeId = it) }
        val mockMvc = mockMvc(controller(logs))

        mockMvc.perform(get("/wallet/admin/charges").param("size", "500"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.page_size").value(100))
    }

    @Test
    fun `findChargeHistory ignores non-whitelisted sort field`() {
        val logs = (1L..3L).map { chargeLog(chargeId = it) }
        val mockMvc = mockMvc(controller(logs))

        // 허용 외 정렬 필드 → 무시되고 기본 정렬(chargeId DESC) 적용
        mockMvc.perform(get("/wallet/admin/charges").param("sort", "detailReason,asc"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.charges[0].charge_id").value(3))
    }

    @Test
    fun `findWalletPoints returns snake_case wallets sorted by point desc`() {
        val wallets = listOf(Wallet(1L, 300), Wallet(2L, 1000), Wallet(3L, 0))
        val mockMvc = mockMvc(controller(wallets = wallets))

        mockMvc.perform(get("/wallet/admin/points").param("sort", "point,desc"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.wallets.length()").value(3))
            .andExpect(jsonPath("$.wallets[0].user_id").value(2))
            .andExpect(jsonPath("$.wallets[0].point").value(1000))
            .andExpect(jsonPath("$.total_count").value(3))
            .andExpect(jsonPath("$.page_size").value(100))
    }

    @Test
    fun `findWalletPoints ignores non-whitelisted sort field and uses userId asc`() {
        val wallets = listOf(Wallet(2L, 300), Wallet(1L, 1000))
        val mockMvc = mockMvc(controller(wallets = wallets))

        mockMvc.perform(get("/wallet/admin/points").param("sort", "version,desc"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.wallets[0].user_id").value(1))
    }

    @Test
    fun `findWalletPoints breaks point ties by userId asc`() {
        val wallets = listOf(Wallet(3L, 500), Wallet(1L, 500), Wallet(2L, 500), Wallet(4L, 900))
        val mockMvc = mockMvc(controller(wallets = wallets))

        mockMvc.perform(get("/wallet/admin/points").param("sort", "point,desc"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.wallets[0].user_id").value(4))
            .andExpect(jsonPath("$.wallets[1].user_id").value(1))
            .andExpect(jsonPath("$.wallets[2].user_id").value(2))
            .andExpect(jsonPath("$.wallets[3].user_id").value(3))
    }

    @Test
    fun `both endpoints validate operation_key and enforce the raw 100 user limit`() {
        val mvc = mockMvc(controller(wallets = listOf(Wallet(1L, 100))))
        for (action in listOf("charge", "deduct")) {
            fun submit(count: Int, key: String) = mvc.perform(
                post("/wallet/admin/$action").contentType(MediaType.APPLICATION_JSON)
                    .content("""{"user_ids":${List(count) { 1 }},"amount":50,"reason":"test","operation_key":"$key"}"""),
            )
            val key = java.util.UUID.randomUUID().toString()
            submit(1, "").andExpect(status().isBadRequest)
            submit(1, "1-1-1-1-1").andExpect(status().isBadRequest)
            submit(101, key).andExpect(status().isBadRequest)
            submit(100, key).andExpect(status().isOk).andExpect(jsonPath("$.results.length()").value(1))
            submit(1, key).andExpect(status().isOk).andExpect(jsonPath("$.failed_count").value(0))
        }
    }

    @Test
    fun `operation_key binds the endpoint before executing any user`() {
        val mvc = mockMvc(controller(wallets = listOf(Wallet(1L, 100))))
        val body = """{"user_ids":[1],"amount":50,"reason":"test","operation_key":"${java.util.UUID.randomUUID()}"}"""
        mvc.perform(post("/wallet/admin/charge").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isOk).andExpect(jsonPath("$.charged_count").value(1))
        mvc.perform(post("/wallet/admin/deduct").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isConflict)
    }

    @Test
    fun `deductWallets returns snake_case report with partial failure`() {
        val wallets = listOf(Wallet(1L, 1000), Wallet(2L, 100))
        val mockMvc = mockMvc(controller(wallets = wallets))

        mockMvc.perform(
            post("/wallet/admin/deduct")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"user_ids":[1,2],"amount":500,"reason":"오충전 회수"}"""),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.deducted_count").value(1))
            .andExpect(jsonPath("$.failed_count").value(1))
            .andExpect(jsonPath("$.results[0].user_id").value(1))
            .andExpect(jsonPath("$.results[0].status").value("DEDUCTED"))
            .andExpect(jsonPath("$.results[1].status").value("FAILED"))
            .andExpect(jsonPath("$.results[1].message").value("INSUFFICIENT_POINTS"))
    }

    @Test
    fun `deductWallets rejects non-positive amount`() {
        val mockMvc = mockMvc(controller(wallets = listOf(Wallet(1L, 1000))))

        mockMvc.perform(
            post("/wallet/admin/deduct")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"user_ids":[1],"amount":0,"reason":"회수"}"""),
        )
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `batch history and retry use authenticated owner and preserve the operation key`() {
        val controller = controller(wallets = listOf(Wallet(1L, 1000)))
        val key = UUID.randomUUID().toString()
        val owner = mockMvc(controller)
        val other = mockMvc(controller, ADMIN.copy(userId = ADMIN.userId + 1))
        owner.perform(post("/wallet/admin/charge").contentType(MediaType.APPLICATION_JSON)
            .content("""{"user_ids":[1,2,1],"amount":50,"reason":" test ","operation_key":"$key"}"""))
            .andExpect(status().isOk)
        owner.perform(listRequest().param("page", "0").param("size", "20"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.total_count").value(1))
            .andExpect(jsonPath("$.batches[0].operation_key").value(key))
            .andExpect(jsonPath("$.batches[0].recipient_ids.length()").value(2))
            .andExpect(jsonPath("$.batches[0].successful_user_ids[0]").value(1))
        val otherId = ADMIN.userId + 1
        other.perform(listRequest(otherId)).andExpect(jsonPath("$.total_count").value(0))
        other.perform(retryRequest(key, otherId)).andExpect(status().isNotFound)
        owner.perform(retryRequest(key))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.operation_key").value(key))
            .andExpect(jsonPath("$.action").value("CHARGE"))
            .andExpect(jsonPath("$.reason").value(" test "))
            .andExpect(jsonPath("$.completed").value(true))
            .andExpect(jsonPath("$.successful_user_ids.length()").value(1))
    }

    @Test
    fun `batch endpoints reject identity alone or grants for a different actor scope or UUID`() {
        val mvc = mockMvc(controller(allowHistoryCalls = false))
        val key = UUID.randomUUID().toString()
        mvc.perform(get("/wallet/admin/batches")).andExpect(status().isForbidden)
        mvc.perform(post("/wallet/admin/batches/$key/retry")).andExpect(status().isForbidden)
        mvc.perform(listRequest(ADMIN.userId + 1)).andExpect(status().isForbidden)
        mvc.perform(listRequest().header(AuthHeaders.ADMIN_GRANT, grant(AdminGrantScope.WALLET_BATCH_LIST)))
            .andExpect(status().isForbidden)
        val retryPath = "/wallet/admin/batches/$key/retry"
        mvc.perform(post(retryPath).header(AuthHeaders.ADMIN_GRANT, grant(AdminGrantScope.WALLET_BATCH_LIST)))
            .andExpect(status().isForbidden)
        mvc.perform(post(retryPath).header(AuthHeaders.ADMIN_GRANT,
            grant(AdminGrantScope.WALLET_BATCH_RETRY, target = UUID.randomUUID().toString())))
            .andExpect(status().isForbidden)
    }

    @Test
    fun `missing public key disables only wallet batch listing and retry`() {
        val mvc = mockMvc(controller(publicKey = "", allowHistoryCalls = false))
        mvc.perform(listRequest()).andExpect(status().isForbidden)
        mvc.perform(retryRequest(UUID.randomUUID().toString())).andExpect(status().isForbidden)
        mvc.perform(get("/wallet/admin/charges")).andExpect(status().isOk)
    }

    private fun listRequest(userId: Long = ADMIN.userId) = get("/wallet/admin/batches")
        .header(AuthHeaders.ADMIN_GRANT, grant(AdminGrantScope.WALLET_BATCH_LIST, userId))

    private fun retryRequest(key: String, userId: Long = ADMIN.userId) = post("/wallet/admin/batches/$key/retry")
        .header(AuthHeaders.ADMIN_GRANT, grant(AdminGrantScope.WALLET_BATCH_RETRY, userId, key))

    private fun grant(scope: AdminGrantScope, userId: Long = ADMIN.userId, target: String = "") =
        requireNotNull(signer.issue(scope, userId, target))

    private class FakeChargeLogRepository(initial: List<ChargeLog>) : ChargeLogRepository {
        private val logs = initial.toList()
        override fun findByPaymentId(paymentId: Long): ChargeLog? = logs.firstOrNull { it.paymentId == paymentId }
        override fun findAll(pageable: Pageable): Page<ChargeLog> {
            val sorted = sortDescById(logs, pageable)
            val from = (pageable.pageNumber * pageable.pageSize).coerceAtMost(sorted.size)
            val to = (from + pageable.pageSize).coerceAtMost(sorted.size)
            return PageImpl(sorted.subList(from, to), pageable, sorted.size.toLong())
        }
        override fun findByUserId(userId: Long, pageable: Pageable): Page<ChargeLog> {
            val filtered = logs.filter { it.userId == userId }
            val sorted = sortDescById(filtered, pageable)
            val from = (pageable.pageNumber * pageable.pageSize).coerceAtMost(sorted.size)
            val to = (from + pageable.pageSize).coerceAtMost(sorted.size)
            return PageImpl(sorted.subList(from, to), pageable, sorted.size.toLong())
        }
        override fun save(chargeLog: ChargeLog): ChargeLog = chargeLog
        override fun saveAll(chargeLogs: List<ChargeLog>): List<ChargeLog> = chargeLogs

        private fun sortDescById(source: List<ChargeLog>, pageable: Pageable): List<ChargeLog> {
            val order = pageable.sort.firstOrNull() ?: return source.sortedByDescending { it.chargeId }
            val comparator = compareBy<ChargeLog> { it.chargeId }
            return source.sortedWith(if (order.isAscending) comparator else comparator.reversed())
        }
    }

    private class InMemoryWalletRepository(initial: List<Wallet>) : WalletRepository {
        private val wallets = initial.associateBy { it.userId }.toMutableMap()
        override fun findByUserId(userId: Long): Wallet? = wallets[userId]
        override fun findAll(pageable: Pageable): Page<Wallet> {
            val comparator = pageable.sort.map { order ->
                val base: Comparator<Wallet> =
                    if (order.property == "point") compareBy { it.point } else compareBy { it.userId }
                if (order.isAscending) base else base.reversed()
            }.reduceOrNull { acc, next -> acc.then(next) } ?: compareBy { it.userId }
            val sorted = wallets.values.sortedWith(comparator)
            val from = (pageable.pageNumber * pageable.pageSize).coerceAtMost(sorted.size)
            val to = (from + pageable.pageSize).coerceAtMost(sorted.size)
            return PageImpl(sorted.subList(from, to), pageable, sorted.size.toLong())
        }
        override fun save(wallet: Wallet): Wallet = wallet.also { wallets[it.userId] = it }
    }

    private companion object {
        val ADMIN = AuthPrincipal(userId = 99L)
    }
}
