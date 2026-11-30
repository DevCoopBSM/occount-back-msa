package devcoop.occount.payment.application.usecase.wallet.admindeduct

import devcoop.occount.core.common.exception.BusinessBaseException
import devcoop.occount.payment.application.exception.WalletNotFoundException
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.stereotype.Service

/**
 * 어드민이 여러 회원의 포인트를 일괄 차감한다.
 * 사용자별 독립 트랜잭션([WalletDeductProcessor])으로 처리하여 부분 성공을 허용하고, 결과 리포트를 반환한다.
 * 잔액이 부족한 회원은 차감하지 않고 실패(INSUFFICIENT_POINTS)로 보고한다.
 */
@Service
class AdminDeductWalletUseCase(
    private val walletDeductProcessor: WalletDeductProcessor,
) {
    fun deduct(command: AdminDeductCommand): AdminDeductResult {
        val results = command.userIds.distinct().map { userId ->
            try {
                walletDeductProcessor.deduct(userId, command.amount, command.reason, command.adminId)
                AdminDeductItemResult.deducted(userId)
            } catch (e: WalletNotFoundException) {
                AdminDeductItemResult.failed(userId, "WALLET_NOT_FOUND")
            } catch (e: OptimisticLockingFailureException) {
                AdminDeductItemResult.failed(userId, "CONCURRENT_MODIFICATION")
            } catch (e: BusinessBaseException) {
                AdminDeductItemResult.failed(userId, e.errorMessage.name)
            }
        }
        return AdminDeductResult(results)
    }
}
