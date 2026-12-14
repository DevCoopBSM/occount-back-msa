-- Existing kiosk_qr_session table only. Stop all legacy QR traffic first; do not run
-- old and new poll handlers concurrently. Fresh tables are created from entity metadata.
USE occount_member;

ALTER TABLE kiosk_qr_session ADD COLUMN redemption_secret_digest VARCHAR(44) NULL;
-- The kiosk never received a secret for these short-lived sessions. Require re-issuance.
DELETE FROM kiosk_qr_session WHERE redemption_secret_digest IS NULL;
ALTER TABLE kiosk_qr_session MODIFY COLUMN redemption_secret_digest VARCHAR(44) NOT NULL;
