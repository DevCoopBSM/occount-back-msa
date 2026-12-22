-- Apply on occount_payment after 20261217_admin_wallet_batch.sql and before deploying batch history.
USE occount_payment;

ALTER TABLE admin_wallet_batch ADD COLUMN action VARCHAR(6) NULL;
ALTER TABLE admin_wallet_batch ADD COLUMN recipient_ids TEXT NULL;
ALTER TABLE admin_wallet_batch ADD COLUMN amount INT NULL;
ALTER TABLE admin_wallet_batch ADD COLUMN reason VARCHAR(255) NULL;
ALTER TABLE admin_wallet_batch ADD COLUMN created_at TIMESTAMP(6) NULL DEFAULT NULL;
ALTER TABLE admin_wallet_batch ADD COLUMN completed BOOLEAN NOT NULL DEFAULT FALSE;
CREATE INDEX idx_admin_wallet_batch_history ON admin_wallet_batch (admin_id, created_at, operation_key);
