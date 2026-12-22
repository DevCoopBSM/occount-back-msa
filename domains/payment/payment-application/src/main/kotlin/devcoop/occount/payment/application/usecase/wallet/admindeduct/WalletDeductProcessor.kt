package devcoop.occount.payment.application.usecase.wallet.admindeduct

import devcoop.occount.payment.application.exception.WalletNotFoundException
import devcoop.occount.payment.application.output.AdminWalletBatch
import devcoop.occount.payment.application.output.ChargeLogRepository
import devcoop.occount.payment.application.output.WalletRepository
import devcoop.occount.payment.domain.wallet.ChargeLog
import devcoop.occount.payment.domain.wallet.ChargeReason
import devcoop.occount.payment.domain.wallet.PointTransaction
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * 어드민 차감의 사용자 단건 처리 단위.
 * 차감 이력은 충전 로그에 ADMIN 사유 + 음수 change_amount 로 남긴다
 * (charge_type 컬럼이 MySQL ENUM 으로 생성되어 있어 새 enum 값을 추가하면 스키마 변경이 필요하기 때문).
 */
@Component
class WalletDeductProcessor(
    private val walletRepository: WalletRepository,
    private val chargeLogRepository: ChargeLogRepository,
) {
    @Transactional
    fun deduct(userId: Long, amount: Int, reason: String, adminId: Long, batch: AdminWalletBatch?) {
        if (batch != null && !batch.claim(userId)) return
        val wallet = walletRepository.findByUserId(userId) ?: throw WalletNotFoundException()

        val beforePoint = wallet.point
        val updatedWallet = walletRepository.save(wallet.deduct(amount))

        chargeLogRepository.save(
            ChargeLog(
                userId = userId,
                pointTransaction = PointTransaction(
                    beforePoint = beforePoint,
                    changeAmount = -amount,
                    afterPoint = updatedWallet.point,
                ),
                chargeReason = ChargeReason.ADMIN,
                detailReason = reason,
                chargedBy = adminId,
            ),
        )
    }
}
