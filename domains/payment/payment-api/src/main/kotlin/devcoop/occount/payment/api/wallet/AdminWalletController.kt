package devcoop.occount.payment.api.wallet

import devcoop.occount.core.common.auth.AdminGrantScope
import devcoop.occount.core.common.auth.AdminGrantVerifier
import devcoop.occount.core.common.auth.AuthHeaders
import devcoop.occount.core.common.auth.AuthPrincipal
import devcoop.occount.core.common.auth.AuthUser
import devcoop.occount.payment.api.dto.request.AdminChargeWalletRequest
import devcoop.occount.payment.api.dto.request.AdminDeductWalletRequest
import devcoop.occount.payment.api.dto.response.AdminChargeWalletResponse
import devcoop.occount.payment.api.dto.response.AdminDeductWalletResponse
import devcoop.occount.payment.api.dto.response.AdminWalletBatchListResponse
import devcoop.occount.payment.api.dto.response.AdminWalletBatchResponse
import devcoop.occount.payment.application.query.chargelog.AdminChargeLogListResponse
import devcoop.occount.payment.application.query.chargelog.AdminChargeLogQueryService
import devcoop.occount.payment.application.usecase.wallet.admincharge.AdminChargeCommand
import devcoop.occount.payment.application.query.wallet.AdminWalletListResponse
import devcoop.occount.payment.application.query.wallet.AdminWalletQueryService
import devcoop.occount.payment.application.usecase.wallet.AdminWalletBatchHistoryService
import devcoop.occount.payment.application.usecase.wallet.admincharge.AdminChargeWalletUseCase
import devcoop.occount.payment.application.usecase.wallet.admindeduct.AdminDeductCommand
import devcoop.occount.payment.application.usecase.wallet.admindeduct.AdminDeductWalletUseCase
import jakarta.servlet.http.HttpServletRequest
import jakarta.validation.Valid
import java.util.UUID
import org.springframework.beans.factory.annotation.Value
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import org.springframework.data.web.PageableDefault
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

/**
 * 관리자 전용 지갑(포인트) 운영 API.
 * 역할은 게이트웨이에서 검사하며, 일괄 작업 조회/재시도는 게이트웨이 서명도 검증한다.
 */
@RestController
@RequestMapping("/wallet")
class AdminWalletController(
    private val adminChargeWalletUseCase: AdminChargeWalletUseCase,
    private val adminChargeLogQueryService: AdminChargeLogQueryService,
    private val adminDeductWalletUseCase: AdminDeductWalletUseCase,
    private val adminWalletQueryService: AdminWalletQueryService,
    private val adminWalletBatchHistoryService: AdminWalletBatchHistoryService,
    @Value("\${ADMIN_GRANT_PUBLIC_KEY:}") adminGrantPublicKey: String,
) {
    private val grantVerifier = AdminGrantVerifier.fromBase64(adminGrantPublicKey)

    companion object {
        private const val MAX_PAGE_SIZE = 100
        private val ALLOWED_SORT_FIELDS = setOf("chargeId", "chargeDate")
        private val DEFAULT_SORT = Sort.by(Sort.Direction.DESC, "chargeId")
        private val ALLOWED_WALLET_SORT_FIELDS = setOf("userId", "point")
        private val DEFAULT_WALLET_SORT = Sort.by(Sort.Direction.ASC, "userId")
    }

    @PostMapping("/admin/charge")
    fun chargeWallets(
        @AuthUser principal: AuthPrincipal,
        @Valid @RequestBody request: AdminChargeWalletRequest,
    ): AdminChargeWalletResponse {
        val result = adminChargeWalletUseCase.charge(
            AdminChargeCommand(
                adminId = principal.userId,
                userIds = request.userIds,
                amount = request.amount,
                reason = request.reason,
                operationKey = request.operationKey?.let(UUID::fromString),
            ),
        )
        return AdminChargeWalletResponse.from(result)
    }

    @PostMapping("/admin/deduct")
    fun deductWallets(
        @AuthUser principal: AuthPrincipal,
        @Valid @RequestBody request: AdminDeductWalletRequest,
    ): AdminDeductWalletResponse {
        val result = adminDeductWalletUseCase.deduct(
            AdminDeductCommand(
                adminId = principal.userId,
                userIds = request.userIds,
                amount = request.amount,
                reason = request.reason,
                operationKey = request.operationKey?.let(UUID::fromString),
            ),
        )
        return AdminDeductWalletResponse.from(result)
    }

    @GetMapping("/admin/batches")
    fun findBatches(
        @AuthUser principal: AuthPrincipal,
        @PageableDefault(size = 20) pageable: Pageable,
        request: HttpServletRequest,
    ): AdminWalletBatchListResponse {
        requireBatchGrant(request, AdminGrantScope.WALLET_BATCH_LIST, principal)
        val size = pageable.pageSize.coerceAtMost(MAX_PAGE_SIZE)
        val page = adminWalletBatchHistoryService.list(principal.userId, pageable.pageNumber.toLong() * size, size)
        return AdminWalletBatchListResponse(page.batches.map(AdminWalletBatchResponse::from), page.totalCount)
    }

    @PostMapping("/admin/batches/{operationKey}/retry")
    fun retryBatch(
        @AuthUser principal: AuthPrincipal,
        @PathVariable operationKey: UUID,
        request: HttpServletRequest,
    ): AdminWalletBatchResponse {
        requireBatchGrant(request, AdminGrantScope.WALLET_BATCH_RETRY, principal, operationKey.toString())
        val batch = adminWalletBatchHistoryService.retry(principal.userId, operationKey)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        return AdminWalletBatchResponse.from(batch)
    }

    private fun requireBatchGrant(
        request: HttpServletRequest,
        scope: AdminGrantScope,
        principal: AuthPrincipal,
        target: String = "",
    ) {
        val proof = request.getHeaders(AuthHeaders.ADMIN_GRANT).asSequence().singleOrNull()
        if (!grantVerifier.valid(proof, request.method, scope, principal.userId, target)) {
            throw ResponseStatusException(HttpStatus.FORBIDDEN)
        }
    }

    @GetMapping("/admin/points")
    fun findWalletPoints(
        @PageableDefault(size = 100, sort = ["userId"], direction = Sort.Direction.ASC) pageable: Pageable,
    ): AdminWalletListResponse {
        val sanitized = sanitizePageable(pageable, ALLOWED_WALLET_SORT_FIELDS, DEFAULT_WALLET_SORT)
        // point 는 중복 값이 많아 페이지 간 순서가 흔들리지 않도록 userId 를 보조 정렬로 둔다
        val stableSort = if (sanitized.sort.getOrderFor("userId") != null) {
            sanitized.sort
        } else {
            sanitized.sort.and(Sort.by(Sort.Direction.ASC, "userId"))
        }
        return adminWalletQueryService.findAll(
            PageRequest.of(sanitized.pageNumber, sanitized.pageSize, stableSort),
        )
    }

    @GetMapping("/admin/charges")
    fun findChargeHistory(
        @PageableDefault(size = 10, sort = ["chargeId"], direction = Sort.Direction.DESC) pageable: Pageable,
    ): AdminChargeLogListResponse {
        return adminChargeLogQueryService.findAll(sanitizePageable(pageable))
    }

    private fun sanitizePageable(
        pageable: Pageable,
        allowedSortFields: Set<String> = ALLOWED_SORT_FIELDS,
        defaultSort: Sort = DEFAULT_SORT,
    ): Pageable {
        val cappedSize = minOf(pageable.pageSize, MAX_PAGE_SIZE)
        val filteredOrders = pageable.sort.filter { it.property in allowedSortFields }.toList()
        val sanitizedSort = if (filteredOrders.isEmpty()) defaultSort else Sort.by(filteredOrders)
        return PageRequest.of(pageable.pageNumber, cappedSize, sanitizedSort)
    }
}
