-- The accounting watchdog: checks run on a schedule; each problem found is an alert that stays
-- open while the problem lasts and resolves itself once it's gone.
CREATE TABLE accounting_alerts (
    id                BIGSERIAL PRIMARY KEY,
    check_code        VARCHAR(50)   NOT NULL,
    -- Identifies the problem (check + what it's about, e.g. SALE_NOT_POSTED:5), so the same
    -- problem found again updates the alert instead of raising another.
    alert_key         VARCHAR(150)  NOT NULL,
    severity          VARCHAR(10)   NOT NULL,
    title             VARCHAR(255)  NOT NULL,
    details           VARCHAR(2000) NOT NULL,
    amount            NUMERIC(18,2),
    link              VARCHAR(255),
    -- OPEN, DISMISSED (known and accepted) or RESOLVED (no longer found).
    status            VARCHAR(20)   NOT NULL DEFAULT 'OPEN',
    times_detected    INTEGER       NOT NULL DEFAULT 1,
    first_detected_at TIMESTAMP     NOT NULL,
    last_detected_at  TIMESTAMP     NOT NULL,
    resolved_at       TIMESTAMP,
    dismissed_at      TIMESTAMP,
    dismissed_by      BIGINT        REFERENCES users (id),
    dismiss_reason    VARCHAR(500)
);
-- At most one live (open or dismissed) alert per problem.
CREATE UNIQUE INDEX uq_accounting_alert_live ON accounting_alerts (alert_key) WHERE status <> 'RESOLVED';
CREATE INDEX idx_accounting_alerts_status ON accounting_alerts (status, severity);

CREATE TABLE accounting_check_runs (
    id           BIGSERIAL PRIMARY KEY,
    trigger      VARCHAR(20) NOT NULL,
    started_at   TIMESTAMP   NOT NULL,
    finished_at  TIMESTAMP,
    checks_run   INTEGER     NOT NULL DEFAULT 0,
    checks_failed INTEGER    NOT NULL DEFAULT 0,
    new_alerts   INTEGER     NOT NULL DEFAULT 0,
    resolved     INTEGER     NOT NULL DEFAULT 0,
    open_alerts  INTEGER     NOT NULL DEFAULT 0,
    -- Per check: code → OK / ISSUES / ERROR message, as JSON text.
    results      TEXT
);
