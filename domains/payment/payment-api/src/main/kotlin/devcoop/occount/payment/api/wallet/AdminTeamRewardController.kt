package devcoop.occount.payment.api.wallet

import devcoop.occount.core.common.auth.AuthPrincipal
import devcoop.occount.core.common.auth.AuthUser
import devcoop.occount.payment.api.dto.request.GrantTeamRewardRequest
import devcoop.occount.payment.api.dto.response.GrantTeamRewardResponse
import devcoop.occount.payment.application.usecase.teamreward.GrantTeamRewardUseCase
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
class AdminTeamRewardController(private val useCase: GrantTeamRewardUseCase) {
    @PostMapping("/wallet/admin/teams/{teamId}/rewards")
    fun grant(
        @PathVariable teamId: Long,
        @AuthUser principal: AuthPrincipal,
        @Valid @RequestBody request: GrantTeamRewardRequest,
    ): GrantTeamRewardResponse = GrantTeamRewardResponse.from(
        useCase.grant(teamId, principal.userId, request.amount, request.operationKey, request.reason),
    )
}
