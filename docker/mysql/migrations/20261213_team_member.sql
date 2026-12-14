-- Fresh team schema only. Skip if these tables already match the design.
USE occount_member;
SET time_zone = '+00:00';

CREATE TABLE team (
    team_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    team_type ENUM('ADMIN','USER') NOT NULL,
    created_by BIGINT NULL COMMENT 'Creating student ID; NULL for admin teams',
    leader_user_id BIGINT NULL,
    join_code_digest BINARY(32) NULL UNIQUE,
    status ENUM('ACTIVE','CLOSING','CLOSED') NOT NULL DEFAULT 'ACTIVE',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    -- Monday of the creation week in Korea; closing a team does not release its slot.
    creation_week_start DATE GENERATED ALWAYS AS (
        DATE(created_at + INTERVAL 9 HOUR) - INTERVAL WEEKDAY(created_at + INTERVAL 9 HOUR) DAY
    ) STORED,
    UNIQUE KEY uq_team_creator_week (created_by, creation_week_start),
    CONSTRAINT ck_team_creator CHECK (
        (team_type = 'ADMIN' AND created_by IS NULL) OR
        (team_type = 'USER' AND created_by IS NOT NULL)
    ),
    CHECK ((team_type = 'ADMIN' AND leader_user_id IS NULL AND join_code_digest IS NULL)
        OR (team_type = 'USER' AND (status = 'CLOSED' OR
            (leader_user_id IS NOT NULL AND join_code_digest IS NOT NULL))))
) ENGINE=InnoDB;

CREATE TABLE team_member (
    membership_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    team_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    joined_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    ended_at DATETIME(6) NULL,
    active_user_id BIGINT GENERATED ALWAYS AS (IF(ended_at IS NULL, user_id, NULL)) STORED,
    UNIQUE KEY uq_active_member (team_id, active_user_id),
    KEY ix_member_teams (user_id, ended_at, team_id),
    FOREIGN KEY (team_id) REFERENCES team(team_id)
) ENGINE=InnoDB;

CREATE TABLE team_leave_request (
    request_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    membership_id BIGINT NOT NULL UNIQUE,
    requested_by BIGINT NOT NULL,
    leave_type ENUM('VOLUNTARY','REMOVAL') NOT NULL,
    reason VARCHAR(500) NOT NULL,
    requested_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    completed_at DATETIME(6) NULL,
    KEY ix_due_leave (completed_at, requested_at),
    CHECK (REGEXP_LIKE(reason, '[^[:space:]]')),
    FOREIGN KEY (membership_id) REFERENCES team_member(membership_id)
) ENGINE=InnoDB;
