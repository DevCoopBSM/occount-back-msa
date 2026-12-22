package devcoop.occount.payment.infrastructure.persistence.wallet

import devcoop.occount.payment.application.exception.AdminWalletKeyConflictException
import devcoop.occount.payment.application.output.AdminWalletBatch
import devcoop.occount.payment.application.output.AdminWalletBatchRepository
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.util.UUID

@Repository
class JdbcAdminWalletBatchRepository(private val jdbc: JdbcTemplate) : AdminWalletBatchRepository {
    override fun bind(adminId: Long, key: UUID, payloadHash: ByteArray): AdminWalletBatch {
        val operationKey = key.toString()
        try {
            jdbc.update(
                "INSERT INTO admin_wallet_batch (admin_id, operation_key, payload_hash) VALUES (?, ?, ?)",
                adminId, operationKey, payloadHash,
            )
        } catch (e: DuplicateKeyException) {
            val original = jdbc.queryForObject(
                "SELECT payload_hash FROM admin_wallet_batch WHERE admin_id = ? AND operation_key = ?",
                ByteArray::class.java, adminId, operationKey,
            )
            if (!payloadHash.contentEquals(original)) throw AdminWalletKeyConflictException()
        }

        return AdminWalletBatch { userId ->
            // The unique insert waits for any competing transaction to commit or roll back.
            try {
                jdbc.update(
                    "INSERT INTO admin_wallet_success (admin_id, operation_key, user_id) VALUES (?, ?, ?)",
                    adminId, operationKey, userId,
                )
                true
            } catch (e: DuplicateKeyException) {
                false
            }
        }
    }
}
