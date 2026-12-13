package devcoop.occount.payment.infrastructure.persistence.teamreward

import devcoop.occount.payment.application.output.TeamRewardRepository
import devcoop.occount.payment.application.usecase.teamreward.RecordedTeamPoint
import devcoop.occount.payment.application.usecase.teamreward.TeamRewardCommand
import devcoop.occount.payment.application.usecase.teamreward.TeamRewardResult
import devcoop.occount.payment.domain.teamreward.TeamRewardCredit
import devcoop.occount.payment.domain.teamreward.TeamRewardWallet
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.support.GeneratedKeyHolder
import org.springframework.stereotype.Repository

@Repository
class JdbcTeamRewardRepository(
    private val jdbc: JdbcTemplate,
) : TeamRewardRepository {
    override fun findByKey(operationKey: String): RecordedTeamPoint? =
        jdbc.query(
            """
            SELECT team_id, kind, actor_user_id, delta, reason, tx_id, balance_after, funding_round
            FROM team_point_history WHERE operation_key = ?
            """.trimIndent(),
            { rs, _ ->
                RecordedTeamPoint(
                    teamId = rs.getLong("team_id"),
                    kind = rs.getString("kind"),
                    adminId = rs.getLong("actor_user_id").takeUnless { rs.wasNull() },
                    amount = rs.getLong("delta"),
                    reason = rs.getString("reason"),
                    result = TeamRewardResult(
                        txId = rs.getLong("tx_id"),
                        balanceAfter = rs.getLong("balance_after"),
                        fundingRound = rs.getLong("funding_round"),
                    ),
                )
            },
            operationKey.toByteArray(Charsets.UTF_8),
        ).singleOrNull()

    override fun lockWallet(teamId: Long): TeamRewardWallet? =
        jdbc.query(
            "SELECT balance, funding_round, status FROM team_point WHERE team_id = ? FOR UPDATE",
            { rs, _ ->
                TeamRewardWallet(
                    balance = rs.getLong("balance"),
                    fundingRound = rs.getLong("funding_round"),
                    status = rs.getString("status"),
                )
            },
            teamId,
        ).singleOrNull()

    override fun saveReward(command: TeamRewardCommand, result: TeamRewardCredit): Long {
        check(
            jdbc.update(
                "UPDATE team_point SET balance = ?, funding_round = ? WHERE team_id = ?",
                result.balanceAfter,
                result.fundingRound,
                command.teamId,
            ) == 1,
        ) { "Locked team wallet was not updated" }

        val keys = GeneratedKeyHolder()
        jdbc.update({ connection ->
            connection.prepareStatement(
                """
                INSERT INTO team_point_history
                    (team_id, kind, delta, balance_after, actor_user_id, funding_round, reason, operation_key)
                VALUES (?, 'REWARD', ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
                arrayOf("tx_id"),
            ).apply {
                setLong(1, command.teamId)
                setLong(2, command.amount)
                setLong(3, result.balanceAfter)
                setLong(4, command.adminId)
                setLong(5, result.fundingRound)
                setString(6, command.reason)
                setBytes(7, command.operationKey.toByteArray(Charsets.UTF_8))
            }
        }, keys)
        return checkNotNull(keys.key).toLong()
    }
}
