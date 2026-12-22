package devcoop.occount.payment.application.usecase.wallet

import devcoop.occount.payment.application.output.AdminWalletBatchAction
import devcoop.occount.payment.application.output.AdminWalletBatchHistoryRepository
import devcoop.occount.payment.application.output.AdminWalletBatchSnapshot
import devcoop.occount.payment.application.usecase.wallet.admincharge.AdminChargeCommand
import devcoop.occount.payment.application.usecase.wallet.admincharge.AdminChargeWalletUseCase
import devcoop.occount.payment.application.usecase.wallet.admindeduct.AdminDeductCommand
import devcoop.occount.payment.application.usecase.wallet.admindeduct.AdminDeductWalletUseCase
import org.springframework.stereotype.Service
import java.util.UUID

@Service
class AdminWalletBatchHistoryService(
    private val batches: AdminWalletBatchHistoryRepository,
    private val charges: AdminChargeWalletUseCase,
    private val deductions: AdminDeductWalletUseCase,
) {
    fun list(adminId: Long, offset: Long, size: Int) = batches.list(adminId, offset, size)

    fun retry(adminId: Long, key: UUID): AdminWalletBatchSnapshot? {
        val batch = batches.find(adminId, key) ?: return null
        val (action, userIds, amount, reason) = batch.payload
        // Never derive a mutation from the success list. Each recipient is re-claimed transactionally.
        when (action) {
            AdminWalletBatchAction.CHARGE -> charges.charge(AdminChargeCommand(adminId, userIds, amount, reason, key))
            AdminWalletBatchAction.DEDUCT -> deductions.deduct(AdminDeductCommand(adminId, userIds, amount, reason, key))
        }
        return batches.find(adminId, key)
    }
}
