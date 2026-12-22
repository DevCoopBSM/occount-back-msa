package devcoop.occount.payment.application.usecase.wallet.admindeduct

import devcoop.occount.core.common.exception.BusinessBaseException
import devcoop.occount.payment.application.exception.WalletNotFoundException
import devcoop.occount.payment.application.output.AdminWalletBatchAction
import devcoop.occount.payment.application.output.AdminWalletBatchPayload
import devcoop.occount.payment.application.output.AdminWalletBatchRepository
import devcoop.occount.payment.application.usecase.wallet.bindBatch
import org.slf4j.LoggerFactory
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.stereotype.Service

/**
 * 어드민이 여러 회원의 포인트를 일괄 차감한다.
 * 사용자별 독립 트랜잭션([WalletDeductProcessor])으로 처리하여 부분 성공을 허용하고, 결과 리포트를 반환한다.
 * 잔액이 부족한 회원은 차감하지 않고 실패(INSUFFICIENT_POINTS)로 보고한다.
 * 예상치 못한 예외도 해당 회원만 실패로 격리한다. 앞서 커밋된 차감 결과가 응답에서 누락되면
 * 관리자가 같은 요청을 재시도해 중복 차감될 수 있기 때문이다.
 */
@Service
class AdminDeductWalletUseCase(
    private val walletDeductProcessor: WalletDeductProcessor,
    private val batches: AdminWalletBatchRepository,
) {
    companion object {
        private val log = LoggerFactory.getLogger(AdminDeductWalletUseCase::class.java)
    }

    fun deduct(command: AdminDeductCommand): AdminDeductResult {
        val recipients = command.userIds.distinct()
        val batch = batches.bindBatch(
            command.adminId, command.operationKey,
            AdminWalletBatchPayload(AdminWalletBatchAction.DEDUCT, command.userIds, command.amount, command.reason),
        )
        val results = recipients.map { userId ->
            try {
                walletDeductProcessor.deduct(userId, command.amount, command.reason, command.adminId, batch)
                AdminDeductItemResult.deducted(userId)
            } catch (e: WalletNotFoundException) {
                AdminDeductItemResult.failed(userId, "WALLET_NOT_FOUND")
            } catch (e: OptimisticLockingFailureException) {
                AdminDeductItemResult.failed(userId, "CONCURRENT_MODIFICATION")
            } catch (e: BusinessBaseException) {
                AdminDeductItemResult.failed(userId, e.errorMessage.name)
            } catch (e: Exception) {
                log.error("어드민 포인트 차감 중 예상치 못한 오류 userId={}", userId, e)
                AdminDeductItemResult.failed(userId, "UNEXPECTED_ERROR")
            }
        }
        batch?.complete()
        return AdminDeductResult(results)
    }
}
