-- Fresh team schema only. Skip if these tables already match the design.
USE occount_payment;
SET time_zone = '+00:00';

CREATE TABLE team_point (
    team_id BIGINT NOT NULL PRIMARY KEY,
    balance BIGINT NOT NULL DEFAULT 0,
    funding_round BIGINT NOT NULL DEFAULT 0,
    total_limit BIGINT NULL,
    weekly_limit BIGINT NULL,
    status ENUM('ACTIVE','CLOSING','CLOSED') NOT NULL DEFAULT 'ACTIVE',
    CHECK (balance >= 0 AND funding_round >= 0),
    CHECK (total_limit IS NULL OR total_limit >= 0),
    CHECK (weekly_limit IS NULL OR weekly_limit >= 0)
) ENGINE=InnoDB;

CREATE TABLE team_point_history (
    tx_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    team_id BIGINT NOT NULL,
    kind ENUM('REWARD','TOP_UP','ADMIN_DEBIT','PURCHASE','REFUND') NOT NULL,
    delta BIGINT NOT NULL,
    balance_after BIGINT NOT NULL,
    actor_user_id BIGINT NULL COMMENT 'NULL for system action',
    spender_user_id BIGINT NULL COMMENT 'Original purchaser for PURCHASE and REFUND',
    order_id BIGINT NULL,
    original_tx_id BIGINT NULL,
    funding_round BIGINT NOT NULL,
    usage_week DATE NULL COMMENT 'Purchase week; copied from original transaction on refund',
    reason VARCHAR(500) NULL,
    operation_key VARBINARY(128) NOT NULL UNIQUE,
    occurred_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    purchase_order_id BIGINT GENERATED ALWAYS AS (IF(kind = 'PURCHASE', order_id, NULL)) STORED,
    UNIQUE KEY uq_team_debit_per_order (purchase_order_id),
    UNIQUE KEY uq_team_tx (team_id, tx_id),
    FOREIGN KEY (team_id) REFERENCES team_point(team_id),
    FOREIGN KEY (team_id, original_tx_id) REFERENCES team_point_history(team_id, tx_id),
    KEY ix_team_history (team_id, occurred_at, tx_id),
    KEY ix_member_round (team_id, spender_user_id, funding_round),
    KEY ix_member_week (team_id, spender_user_id, usage_week),
    CHECK (balance_after >= 0 AND funding_round >= 0),
    CHECK ((kind IN ('PURCHASE','ADMIN_DEBIT') AND delta < 0)
        OR (kind IN ('REWARD','TOP_UP','REFUND') AND delta > 0)),
    CHECK ((kind IN ('PURCHASE','REFUND') AND order_id IS NOT NULL AND spender_user_id IS NOT NULL AND usage_week IS NOT NULL)
        OR (kind NOT IN ('PURCHASE','REFUND') AND order_id IS NULL AND spender_user_id IS NULL AND usage_week IS NULL)),
    CHECK ((kind = 'REFUND') = (original_tx_id IS NOT NULL))
) ENGINE=InnoDB;
