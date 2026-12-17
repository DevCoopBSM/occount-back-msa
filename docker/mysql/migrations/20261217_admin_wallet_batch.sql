-- Apply on occount_payment before deploying any keyed callers.
USE occount_payment;

CREATE TABLE IF NOT EXISTS admin_wallet_batch (
    admin_id BIGINT NOT NULL,
    operation_key CHAR(36) NOT NULL,
    payload_hash BINARY(32) NOT NULL,
    PRIMARY KEY (admin_id, operation_key)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS admin_wallet_success (
    admin_id BIGINT NOT NULL,
    operation_key CHAR(36) NOT NULL,
    user_id BIGINT NOT NULL,
    PRIMARY KEY (admin_id, operation_key, user_id),
    FOREIGN KEY (admin_id, operation_key) REFERENCES admin_wallet_batch (admin_id, operation_key)
) ENGINE=InnoDB;
