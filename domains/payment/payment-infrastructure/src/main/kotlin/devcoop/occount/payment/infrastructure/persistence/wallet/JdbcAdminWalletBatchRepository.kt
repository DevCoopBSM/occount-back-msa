package devcoop.occount.payment.infrastructure.persistence.wallet

import devcoop.occount.payment.application.exception.AdminWalletKeyConflictException
import devcoop.occount.payment.application.output.AdminWalletBatch
import devcoop.occount.payment.application.output.AdminWalletBatchAction
import devcoop.occount.payment.application.output.AdminWalletBatchHistoryRepository
import devcoop.occount.payment.application.output.AdminWalletBatchPage
import devcoop.occount.payment.application.output.AdminWalletBatchPayload
import devcoop.occount.payment.application.output.AdminWalletBatchRepository
import devcoop.occount.payment.application.output.AdminWalletBatchSnapshot
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.ResultSetExtractor
import org.springframework.stereotype.Repository
import java.util.UUID

@Repository
class JdbcAdminWalletBatchRepository(private val jdbc: JdbcTemplate) :
    AdminWalletBatchRepository, AdminWalletBatchHistoryRepository {
    override fun bind(adminId: Long, key: UUID, payloadHash: ByteArray, payload: AdminWalletBatchPayload): AdminWalletBatch {
        val operationKey = key.toString()
        try {
            jdbc.update(
                """
                    INSERT INTO admin_wallet_batch
                        (admin_id, operation_key, payload_hash, action, recipient_ids, amount, reason, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP(6))
                """.trimIndent(),
                adminId, operationKey, payloadHash, payload.action.name, payload.userIds.joinToString(","),
                payload.amount, payload.reason,
            )
        } catch (e: DuplicateKeyException) {
            val original = jdbc.queryForObject(
                "SELECT payload_hash FROM admin_wallet_batch WHERE admin_id = ? AND operation_key = ?",
                ByteArray::class.java, adminId, operationKey,
            )
            if (!payloadHash.contentEquals(original)) throw AdminWalletKeyConflictException()
        }

        return AdminWalletBatch(onComplete = { complete(adminId, key) }) { userId ->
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

    private fun complete(adminId: Long, key: UUID) {
        jdbc.update(
            """
                UPDATE admin_wallet_batch SET completed = TRUE
                WHERE admin_id = ? AND operation_key = ? AND created_at IS NOT NULL AND completed = FALSE
            """.trimIndent(), adminId, key.toString(),
        )
    }

    override fun list(adminId: Long, offset: Long, size: Int): AdminWalletBatchPage {
        val batches = selectSnapshots(
            """
                SELECT * FROM admin_wallet_batch WHERE admin_id = ? AND created_at IS NOT NULL
                ORDER BY created_at DESC, operation_key DESC LIMIT ? OFFSET ?
            """.trimIndent(), adminId, size, offset,
        )
        val totalCount = jdbc.queryForObject(
            "SELECT COUNT(*) FROM admin_wallet_batch WHERE admin_id = ? AND created_at IS NOT NULL",
            Long::class.javaObjectType, adminId,
        )!!
        return AdminWalletBatchPage(batches, totalCount)
    }

    override fun find(adminId: Long, key: UUID): AdminWalletBatchSnapshot? = selectSnapshots(
        "SELECT * FROM admin_wallet_batch WHERE admin_id = ? AND operation_key = ? AND created_at IS NOT NULL",
        adminId, key.toString(),
    ).singleOrNull()

    // One statement observes completion and committed successes from the same DB snapshot.
    private fun selectSnapshots(selection: String, vararg args: Any): List<AdminWalletBatchSnapshot> = jdbc.query(
        """
            SELECT b.operation_key, b.action, b.recipient_ids, b.amount, b.reason, b.created_at, b.completed, s.user_id
            FROM ($selection) b
            LEFT JOIN admin_wallet_success s ON s.admin_id = b.admin_id AND s.operation_key = b.operation_key
            ORDER BY b.created_at DESC, b.operation_key DESC, s.user_id
        """.trimIndent(),
        ResultSetExtractor { rs ->
            val batches = linkedMapOf<UUID, Pair<AdminWalletBatchSnapshot, MutableList<Long>>>()
            while (rs.next()) {
                val key = UUID.fromString(rs.getString("operation_key"))
                val (_, successes) = batches.getOrPut(key) {
                    val successfulUserIds = mutableListOf<Long>()
                    AdminWalletBatchSnapshot(
                        operationKey = key,
                        payload = AdminWalletBatchPayload(
                            action = AdminWalletBatchAction.valueOf(rs.getString("action")),
                            userIds = rs.getString("recipient_ids").split(',').map(String::toLong),
                            amount = rs.getInt("amount"),
                            reason = rs.getString("reason"),
                        ),
                        createdAt = rs.getTimestamp("created_at").toInstant(),
                        completed = rs.getBoolean("completed"),
                        successfulUserIds = successfulUserIds,
                    ) to successfulUserIds
                }
                val userId = rs.getLong("user_id")
                if (!rs.wasNull()) successes.add(userId)
            }
            batches.values.map { it.first }
        },
        *args,
    )!!
}
