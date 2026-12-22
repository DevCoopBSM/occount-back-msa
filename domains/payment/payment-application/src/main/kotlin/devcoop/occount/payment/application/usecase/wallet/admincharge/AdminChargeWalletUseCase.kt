package devcoop.occount.payment.application.usecase.wallet.admincharge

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
 * 어드민이 여러 회원에게 포인트를 일괄 충전한다.
 * 사용자별 독립 트랜잭션([WalletChargeProcessor])으로 처리하여 부분 성공을 허용하고, 결과 리포트를 반환한다.
 * 이 클래스 자체에는 트랜잭션을 두지 않는다(성공 건은 각자 커밋되어야 하므로).
 * 예상치 못한 예외도 해당 회원만 실패로 격리한다. 앞서 커밋된 충전 결과가 응답에서 누락되면
 * 관리자가 같은 요청을 재시도해 중복 충전될 수 있기 때문이다.
 */
@Service
class AdminChargeWalletUseCase(
    private val walletChargeProcessor: WalletChargeProcessor,
    private val batches: AdminWalletBatchRepository,
) {
    companion object {
        private val log = LoggerFactory.getLogger(AdminChargeWalletUseCase::class.java)
    }

    fun charge(command: AdminChargeCommand): AdminChargeResult {
        val recipients = command.userIds.distinct()
        val batch = batches.bindBatch(
            command.adminId, command.operationKey,
            AdminWalletBatchPayload(AdminWalletBatchAction.CHARGE, command.userIds, command.amount, command.reason),
        )
        val results = recipients.map { userId ->
            try {
                walletChargeProcessor.charge(userId, command.amount, command.reason, command.adminId, batch)
                AdminChargeItemResult.charged(userId)
            } catch (e: WalletNotFoundException) {
                AdminChargeItemResult.failed(userId, "WALLET_NOT_FOUND")
            } catch (e: OptimisticLockingFailureException) {
                // 동시 수정 충돌 — 해당 사용자만 실패로 격리하고 나머지 사용자는 계속 충전한다.
                AdminChargeItemResult.failed(userId, "CONCURRENT_MODIFICATION")
            } catch (e: BusinessBaseException) {
                AdminChargeItemResult.failed(userId, e.errorMessage.name)
            } catch (e: Exception) {
                log.error("어드민 포인트 충전 중 예상치 못한 오류 userId={}", userId, e)
                AdminChargeItemResult.failed(userId, "UNEXPECTED_ERROR")
            }
        }
        batch?.complete()
        return AdminChargeResult(results)
    }
}
