-- ---------------------------------------------------------------------------
-- Per-user Jenkins tokens, for databases created before them.
--
-- schema.sql already contains both changes for a fresh database; this file is for one that
-- exists. Apply once:
--
--   mysql -h <devops-aurora-writer-endpoint> -u <admin> -p \
--       < orchestrator-repository/src/main/resources/sql/migrations/2026-10-28-per-user-jenkins-tokens.sql
--
-- The table is idempotent. The ALTER is not (MySQL has no ADD COLUMN IF NOT EXISTS) — a
-- "Duplicate column name 'run_as'" error on a second run means it is already applied.
-- ---------------------------------------------------------------------------

USE `deployment_orchestrator`;

CREATE TABLE IF NOT EXISTS `user_jenkins_token`
(
    `email`            VARCHAR(191)  NOT NULL,
    `token_ciphertext` VARCHAR(1024) NOT NULL,
    `valid`            TINYINT(1)    NOT NULL DEFAULT 1,
    `last_error`       VARCHAR(512)           DEFAULT NULL,
    `verified_at`      DATETIME(3)            DEFAULT NULL,
    `created_at`       DATETIME(3)   NOT NULL,
    `updated_at`       DATETIME(3)   NOT NULL,

    PRIMARY KEY (`email`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

ALTER TABLE `flow_execution`
    ADD COLUMN `run_as` VARCHAR(191) DEFAULT NULL AFTER `approved_by`;
