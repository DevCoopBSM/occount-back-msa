CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP FOR "devcoop.occount.member.infrastructure.persistence.team.TeamRepositoryIntegrationTestKt.utcTimestamp";

DROP TABLE IF EXISTS team_leave_request;
DROP TABLE IF EXISTS team_member;
DROP TABLE IF EXISTS team;

CREATE TABLE team (
    team_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    team_type ENUM('ADMIN','USER') NOT NULL,
    created_by BIGINT,
    leader_user_id BIGINT,
    join_code_digest BINARY(32) UNIQUE,
    status ENUM('ACTIVE','CLOSING','CLOSED') DEFAULT 'ACTIVE' NOT NULL,
    created_at DATETIME(6) DEFAULT CURRENT_TIMESTAMP(6) NOT NULL,
    creation_week_start DATE GENERATED ALWAYS AS (CAST(DATE_TRUNC('ISO_WEEK', DATEADD(HOUR, 9, created_at)) AS DATE)),
    UNIQUE (created_by, creation_week_start),
    CHECK ((team_type = 'ADMIN' AND created_by IS NULL) OR (team_type = 'USER' AND created_by IS NOT NULL)),
    CHECK ((team_type = 'ADMIN' AND leader_user_id IS NULL AND join_code_digest IS NULL) OR
           (team_type = 'USER' AND (status = 'CLOSED' OR (leader_user_id IS NOT NULL AND join_code_digest IS NOT NULL))))
);

CREATE TABLE team_member (
    membership_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    team_id BIGINT NOT NULL REFERENCES team(team_id),
    user_id BIGINT NOT NULL,
    joined_at DATETIME(6) DEFAULT CURRENT_TIMESTAMP(6) NOT NULL,
    ended_at DATETIME(6),
    active_user_id BIGINT GENERATED ALWAYS AS (CASE WHEN ended_at IS NULL THEN user_id END),
    UNIQUE (team_id, active_user_id)
);

CREATE TABLE team_leave_request (
    request_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    membership_id BIGINT NOT NULL UNIQUE REFERENCES team_member(membership_id),
    requested_by BIGINT NOT NULL,
    leave_type ENUM('VOLUNTARY','REMOVAL') NOT NULL,
    reason VARCHAR(500) NOT NULL CHECK (REGEXP_LIKE(reason, '\S')),
    requested_at DATETIME(6) DEFAULT CURRENT_TIMESTAMP(6) NOT NULL,
    completed_at DATETIME(6)
);
