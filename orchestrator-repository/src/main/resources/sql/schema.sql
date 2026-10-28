-- ---------------------------------------------------------------------------
-- Deployment Orchestrator schema — devops Aurora (MySQL-compatible).
--
-- Hibernate ddl-auto is deliberately off (same as npm-service), so this file is
-- the source of truth and is applied out of band:
--
--   mysql -h <devops-aurora-writer-endpoint> -u <admin> -p \
--       < orchestrator-repository/src/main/resources/sql/schema.sql
--
-- It is idempotent: every statement is CREATE ... IF NOT EXISTS, so re-running it
-- against an existing database is safe.
-- ---------------------------------------------------------------------------

CREATE DATABASE IF NOT EXISTS `deployment_orchestrator`
    DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

USE `deployment_orchestrator`;

-- ---------------------------------------------------------------------------
-- Access control: who may sign in with Google, and as what.
-- A Google account with no enabled row here cannot log in, whatever domain it is on.
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `app_user`
(
    `id`            BIGINT       NOT NULL AUTO_INCREMENT,
    `email`         VARCHAR(191) NOT NULL,
    `name`          VARCHAR(191)          DEFAULT NULL,
    `picture_url`   VARCHAR(512)          DEFAULT NULL,

    -- READ_ONLY | SRE | RELEASE_MANAGER
    `role`          VARCHAR(32)  NOT NULL DEFAULT 'READ_ONLY',

    `enabled`       TINYINT(1)   NOT NULL DEFAULT 1,
    `last_login_at` DATETIME(3)           DEFAULT NULL,
    `created_at`    DATETIME(3)  NOT NULL,
    `updated_at`    DATETIME(3)  NOT NULL,

    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_app_user_email` (`email`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

-- ---------------------------------------------------------------------------
-- Each user's own Jenkins API token, used with their sign-in email as the Jenkins
-- username. Encrypted (AES-GCM, orchestrator.auth.jenkins-token-key) — never plaintext.
-- `valid` goes to 0 when Jenkins answers 401 for it, which is the UI's cue to ask again.
-- ---------------------------------------------------------------------------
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

-- ---------------------------------------------------------------------------
-- Release flows. `definition` is the whole designer document (stages -> groups ->
-- nodes) as JSON; the columns beside it are the things the list view sorts and
-- filters on.
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `release_flow`
(
    `id`          BIGINT       NOT NULL AUTO_INCREMENT,
    `name`        VARCHAR(191) NOT NULL,
    `description` VARCHAR(1000)         DEFAULT NULL,
    `environment` VARCHAR(64)           DEFAULT NULL,

    -- DRAFT | ACTIVE | ARCHIVED — only ACTIVE flows can be triggered
    `status`      VARCHAR(32)  NOT NULL DEFAULT 'DRAFT',

    -- bumped on every definition change; snapshotted onto each execution
    `version`     INT          NOT NULL DEFAULT 1,

    `definition`  JSON         NOT NULL,

    `created_by`  VARCHAR(191)          DEFAULT NULL,
    `updated_by`  VARCHAR(191)          DEFAULT NULL,
    `created_at`  DATETIME(3)  NOT NULL,
    `updated_at`  DATETIME(3)  NOT NULL,

    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_release_flow_name` (`name`),
    KEY `idx_release_flow_status` (`status`),
    KEY `idx_release_flow_updated_at` (`updated_at`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

-- ---------------------------------------------------------------------------
-- Previous revisions of a flow definition, so a bad edit can be restored instead
-- of rebuilt by hand.
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `release_flow_version`
(
    `id`         BIGINT      NOT NULL AUTO_INCREMENT,
    `flow_id`    BIGINT      NOT NULL,
    `version`    INT         NOT NULL,
    `definition` JSON        NOT NULL,
    `created_by` VARCHAR(191)         DEFAULT NULL,
    `created_at` DATETIME(3) NOT NULL,

    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_flow_version` (`flow_id`, `version`),
    KEY `idx_flow_version_flow` (`flow_id`),
    CONSTRAINT `fk_flow_version_flow` FOREIGN KEY (`flow_id`)
        REFERENCES `release_flow` (`id`) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

-- ---------------------------------------------------------------------------
-- One row per run. `definition_snapshot` is the definition as it was when the run
-- was created, so editing the flow afterwards never rewrites what this run did.
--
-- Claiming a run for execution is `UPDATE ... SET status='RUNNING' WHERE id=? AND
-- status='APPROVED'`; the affected-row count decides the winner, which is what
-- keeps a rest instance and a worker instance from both running the same release.
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `flow_execution`
(
    `id`                  VARCHAR(64)  NOT NULL,
    `flow_id`             BIGINT                DEFAULT NULL,
    `flow_name`           VARCHAR(191) NOT NULL,
    `flow_version`        INT          NOT NULL DEFAULT 1,
    `environment`         VARCHAR(64)           DEFAULT NULL,

    -- DEPLOY | ROLLBACK
    `execution_type`      VARCHAR(32)  NOT NULL DEFAULT 'DEPLOY',

    -- PENDING_APPROVAL | APPROVED | RUNNING | PAUSED | SUCCESS | FAILED | REJECTED | CANCELLED
    `status`              VARCHAR(32)  NOT NULL,

    -- PRE_DEPLOYMENT | DEPLOYMENT | POST_DEPLOYMENT
    `current_stage`       VARCHAR(32)           DEFAULT NULL,

    `definition_snapshot` JSON         NOT NULL,
    `metadata`            JSON                  DEFAULT NULL,

    `triggered_by`        VARCHAR(191)          DEFAULT NULL,
    `approved_by`         VARCHAR(191)          DEFAULT NULL,

    -- whose Jenkins token the run's Jenkins nodes use: whoever last started it (approve,
    -- resume, retry). Added after release — existing databases get it from
    -- sql/migrations/2026-10-28-per-user-jenkins-tokens.sql
    `run_as`              VARCHAR(191)          DEFAULT NULL,

    -- incremented by every retry; node_execution rows carry the attempt they ran in
    `attempt`             INT          NOT NULL DEFAULT 1,

    -- set on a ROLLBACK run: the DEPLOY run it undoes
    `parent_execution_id` VARCHAR(64)           DEFAULT NULL,

    `created_at`          DATETIME(3)  NOT NULL,
    `started_at`          DATETIME(3)           DEFAULT NULL,
    `finished_at`         DATETIME(3)           DEFAULT NULL,
    `updated_at`          DATETIME(3)  NOT NULL,

    PRIMARY KEY (`id`),
    KEY `idx_execution_status` (`status`),
    KEY `idx_execution_updated_at` (`updated_at`),
    KEY `idx_execution_flow` (`flow_id`),
    KEY `idx_execution_parent` (`parent_execution_id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

-- ---------------------------------------------------------------------------
-- One row per node per run. `request` and `response` are what make a query result
-- or a curl body visible in the UI; `status` is what a retry reads to decide which
-- nodes to re-run (anything already SUCCESS/SKIPPED is left alone).
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `node_execution`
(
    `id`            BIGINT       NOT NULL AUTO_INCREMENT,
    `execution_id`  VARCHAR(64)  NOT NULL,

    -- FlowNode.id from the definition snapshot
    `node_id`       VARCHAR(191) NOT NULL,
    `node_name`     VARCHAR(191)          DEFAULT NULL,

    -- JENKINS_JOB | CURL | DB_QUERY | MANUAL_GATE
    `node_type`     VARCHAR(32)  NOT NULL,
    `stage`         VARCHAR(32)  NOT NULL,
    `group_index`   INT          NOT NULL DEFAULT 0,
    `group_name`    VARCHAR(191)          DEFAULT NULL,

    -- PENDING | RUNNING | SUCCESS | FAILED | SKIPPED | FAILED_IGNORED | WAITING_APPROVAL
    `status`        VARCHAR(32)  NOT NULL DEFAULT 'PENDING',

    `attempt`       INT          NOT NULL DEFAULT 0,

    `request`       MEDIUMTEXT            DEFAULT NULL,
    `response`      MEDIUMTEXT            DEFAULT NULL,
    `error_message` TEXT                  DEFAULT NULL,

    -- Jenkins build url, jdbc target, request url — whatever names the side effect
    `external_ref`  VARCHAR(512)          DEFAULT NULL,

    `started_at`    DATETIME(3)           DEFAULT NULL,
    `finished_at`   DATETIME(3)           DEFAULT NULL,
    `duration_ms`   BIGINT                DEFAULT NULL,
    `updated_at`    DATETIME(3)  NOT NULL,

    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_node_execution` (`execution_id`, `node_id`),
    KEY `idx_node_execution_exec` (`execution_id`),
    CONSTRAINT `fk_node_execution_exec` FOREIGN KEY (`execution_id`)
        REFERENCES `flow_execution` (`id`) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

-- ---------------------------------------------------------------------------
-- Append-only run log. A row per line rather than a JSON blob so the UI can page
-- through a long run and follow it live without re-reading the whole log.
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `execution_log`
(
    `id`           BIGINT      NOT NULL AUTO_INCREMENT,
    `execution_id` VARCHAR(64) NOT NULL,
    `node_id`      VARCHAR(191)         DEFAULT NULL,

    -- INFO | RUNNING | SUCCESS | WARN | ERROR
    `level`        VARCHAR(16) NOT NULL DEFAULT 'INFO',

    `message`      TEXT        NOT NULL,
    `created_at`   DATETIME(3) NOT NULL,

    PRIMARY KEY (`id`),
    KEY `idx_execution_log_exec` (`execution_id`, `id`),
    CONSTRAINT `fk_execution_log_exec` FOREIGN KEY (`execution_id`)
        REFERENCES `flow_execution` (`id`) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

-- ---------------------------------------------------------------------------
-- Who approved, rejected, cancelled, resumed, retried or rolled back a run.
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `execution_approval`
(
    `id`           BIGINT       NOT NULL AUTO_INCREMENT,
    `execution_id` VARCHAR(64)  NOT NULL,

    -- APPROVE | REJECT | CANCEL | RESUME | RETRY | ROLLBACK
    `action`       VARCHAR(32)  NOT NULL,

    `actor_email`  VARCHAR(191) NOT NULL,
    `comment`      VARCHAR(1000)         DEFAULT NULL,
    `created_at`   DATETIME(3)  NOT NULL,

    PRIMARY KEY (`id`),
    KEY `idx_execution_approval_exec` (`execution_id`),
    CONSTRAINT `fk_execution_approval_exec` FOREIGN KEY (`execution_id`)
        REFERENCES `flow_execution` (`id`) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

-- ---------------------------------------------------------------------------
-- Everything privileged anyone did, including flow edits and user-list changes.
-- Deliberately not FK'd to the entities it references so it survives their deletion.
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `audit_log`
(
    `id`          BIGINT       NOT NULL AUTO_INCREMENT,
    `actor_email` VARCHAR(191)          DEFAULT NULL,
    `action`      VARCHAR(64)  NOT NULL,
    `entity_type` VARCHAR(64)           DEFAULT NULL,
    `entity_id`   VARCHAR(191)          DEFAULT NULL,
    `detail`      TEXT                  DEFAULT NULL,
    `created_at`  DATETIME(3)  NOT NULL,

    PRIMARY KEY (`id`),
    KEY `idx_audit_log_created_at` (`created_at`),
    KEY `idx_audit_log_entity` (`entity_type`, `entity_id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;
