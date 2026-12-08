-- =============================================================================
-- FITNEXUS — Reporting Read-Model Database Schema (fitnexus_reporting)
-- Isolated OLAP read model with conformed dimensions, pre-aggregated
-- summaries, Indian Financial Year calendar (Apr-Mar), and ETL metadata.
-- Member PII (email, phone, DOB) is intentionally excluded.
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 1. Conformed Dimension Tables
-- -----------------------------------------------------------------------------

CREATE TABLE dim_date (
    date_key            DATE        PRIMARY KEY,
    day_of_week         SMALLINT    NOT NULL,
    day_name            VARCHAR(15) NOT NULL,
    week_of_year        SMALLINT    NOT NULL,
    month_num           SMALLINT    NOT NULL,
    month_name          VARCHAR(15) NOT NULL,
    year_month          CHAR(7)     NOT NULL,
    calendar_year       INT         NOT NULL,
    indian_fy_start_yr  INT         NOT NULL,
    indian_fy_label     VARCHAR(12) NOT NULL,
    indian_fy_quarter   VARCHAR(2)  NOT NULL,
    is_weekend          BOOLEAN     NOT NULL
);

CREATE INDEX idx_dim_date_year_month ON dim_date (year_month);
CREATE INDEX idx_dim_date_indian_fy ON dim_date (indian_fy_label, indian_fy_quarter);

-- Seed calendar dimension from 2024-01-01 to 2028-12-31 (Indian FY: Apr 1 - Mar 31)
INSERT INTO dim_date (
    date_key,
    day_of_week,
    day_name,
    week_of_year,
    month_num,
    month_name,
    year_month,
    calendar_year,
    indian_fy_start_yr,
    indian_fy_label,
    indian_fy_quarter,
    is_weekend
)
SELECT
    d::DATE AS date_key,
    EXTRACT(ISODOW FROM d)::SMALLINT AS day_of_week,
    TRIM(TO_CHAR(d, 'Day')) AS day_name,
    EXTRACT(WEEK FROM d)::SMALLINT AS week_of_year,
    EXTRACT(MONTH FROM d)::SMALLINT AS month_num,
    TRIM(TO_CHAR(d, 'Month')) AS month_name,
    TO_CHAR(d, 'YYYY-MM') AS year_month,
    EXTRACT(YEAR FROM d)::INT AS calendar_year,
    CASE
        WHEN EXTRACT(MONTH FROM d) >= 4 THEN EXTRACT(YEAR FROM d)::INT
        ELSE (EXTRACT(YEAR FROM d)::INT - 1)
    END AS indian_fy_start_yr,
    'FY ' ||
        CASE
            WHEN EXTRACT(MONTH FROM d) >= 4 THEN EXTRACT(YEAR FROM d)::INT
            ELSE (EXTRACT(YEAR FROM d)::INT - 1)
        END
        || '-' ||
        RIGHT((
            CASE
                WHEN EXTRACT(MONTH FROM d) >= 4 THEN EXTRACT(YEAR FROM d)::INT + 1
                ELSE EXTRACT(YEAR FROM d)::INT
            END
        )::TEXT, 2) AS indian_fy_label,
    CASE
        WHEN EXTRACT(MONTH FROM d) BETWEEN 4 AND 6 THEN 'Q1'
        WHEN EXTRACT(MONTH FROM d) BETWEEN 7 AND 9 THEN 'Q2'
        WHEN EXTRACT(MONTH FROM d) BETWEEN 10 AND 12 THEN 'Q3'
        ELSE 'Q4'
    END AS indian_fy_quarter,
    EXTRACT(ISODOW FROM d) IN (6, 7) AS is_weekend
FROM generate_series('2024-01-01'::DATE, '2028-12-31'::DATE, '1 day'::INTERVAL) AS d;

CREATE TABLE dim_location (
    location_id     BIGINT       PRIMARY KEY,
    location_code   VARCHAR(20)  NOT NULL,
    location_name   VARCHAR(120) NOT NULL,
    studio_type     VARCHAR(30)  NOT NULL,
    city            VARCHAR(80)  NOT NULL,
    state           VARCHAR(80)  NOT NULL,
    total_capacity  INT          NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    synced_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_dim_location_code UNIQUE (location_code)
);

CREATE INDEX idx_dim_location_city_status ON dim_location (city, status);

CREATE TABLE dim_membership_plan (
    plan_id         BIGINT        PRIMARY KEY,
    plan_code       VARCHAR(30)   NOT NULL,
    plan_name       VARCHAR(120)  NOT NULL,
    category        VARCHAR(30)   NOT NULL,
    duration_days   INT           NOT NULL,
    list_price_inr  NUMERIC(12,2) NOT NULL,
    is_active       BOOLEAN       NOT NULL,
    synced_at       TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_dim_plan_code UNIQUE (plan_code)
);

CREATE TABLE dim_fitness_class (
    fitness_class_id  BIGINT       PRIMARY KEY,
    location_id       BIGINT       NOT NULL,
    class_code        VARCHAR(30)  NOT NULL,
    title             VARCHAR(120) NOT NULL,
    category          VARCHAR(20)  NOT NULL,
    discipline        VARCHAR(40)  NOT NULL,
    duration_minutes  INT          NOT NULL,
    default_capacity  INT          NOT NULL,
    is_active         BOOLEAN      NOT NULL,
    synced_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_dim_class_code UNIQUE (class_code)
);

CREATE INDEX idx_dim_class_loc_cat ON dim_fitness_class (location_id, category);

-- -----------------------------------------------------------------------------
-- 2. Analytical Summary Tables
-- -----------------------------------------------------------------------------

CREATE TABLE daily_revenue_summary (
    metric_date              DATE          NOT NULL,
    location_id              BIGINT        NOT NULL,
    gross_revenue_inr        NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    tax_collected_inr        NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    discount_total_inr       NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    refund_amount_inr        NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    net_revenue_inr          NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    upi_revenue_inr          NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    card_revenue_inr         NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    net_banking_revenue_inr  NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    cash_revenue_inr         NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    captured_payment_count   INT           NOT NULL DEFAULT 0,
    failed_payment_count     INT           NOT NULL DEFAULT 0,
    refund_count             INT           NOT NULL DEFAULT 0,
    last_synced_at           TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    PRIMARY KEY (metric_date, location_id)
);

CREATE INDEX idx_daily_rev_date ON daily_revenue_summary (metric_date);
CREATE INDEX idx_daily_rev_loc_date ON daily_revenue_summary (location_id, metric_date DESC);

CREATE TABLE location_revenue_summary (
    year_month                CHAR(7)       NOT NULL,
    location_id               BIGINT        NOT NULL,
    gross_revenue_inr         NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    refund_amount_inr         NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    net_revenue_inr           NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    avg_ticket_size_inr       NUMERIC(12,2) NOT NULL DEFAULT 0.00,
    captured_payment_count    INT           NOT NULL DEFAULT 0,
    refund_count              INT           NOT NULL DEFAULT 0,
    active_paying_members     INT           NOT NULL DEFAULT 0,
    revenue_per_capacity_inr  NUMERIC(12,2) NOT NULL DEFAULT 0.00,
    last_synced_at            TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    PRIMARY KEY (year_month, location_id)
);

CREATE INDEX idx_loc_rev_loc ON location_revenue_summary (location_id, year_month DESC);

CREATE TABLE membership_summary (
    snapshot_date                DATE          NOT NULL,
    location_id                  BIGINT        NOT NULL,
    plan_id                      BIGINT        NOT NULL,
    active_subscriptions         INT           NOT NULL DEFAULT 0,
    expired_subscriptions        INT           NOT NULL DEFAULT 0,
    paused_subscriptions         INT           NOT NULL DEFAULT 0,
    cancelled_subscriptions      INT           NOT NULL DEFAULT 0,
    pending_subscriptions        INT           NOT NULL DEFAULT 0,
    monthly_recurring_value_inr  NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    last_synced_at               TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    PRIMARY KEY (snapshot_date, location_id, plan_id)
);

CREATE INDEX idx_mem_sum_loc_date ON membership_summary (location_id, snapshot_date DESC);

CREATE TABLE membership_lifecycle_metrics (
    metric_date          DATE         NOT NULL,
    location_id          BIGINT       NOT NULL,
    new_signups_count    INT          NOT NULL DEFAULT 0,
    renewals_count       INT          NOT NULL DEFAULT 0,
    cancellations_count  INT          NOT NULL DEFAULT 0,
    expirations_count    INT          NOT NULL DEFAULT 0,
    paused_count         INT          NOT NULL DEFAULT 0,
    net_member_change    INT          NOT NULL DEFAULT 0,
    churn_rate_pct       NUMERIC(6,2) NOT NULL DEFAULT 0.00,
    last_synced_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    PRIMARY KEY (metric_date, location_id)
);

CREATE INDEX idx_mem_life_date ON membership_lifecycle_metrics (metric_date);
CREATE INDEX idx_mem_life_loc_date ON membership_lifecycle_metrics (location_id, metric_date DESC);

CREATE TABLE class_attendance_summary (
    metric_date                  DATE         NOT NULL,
    location_id                  BIGINT       NOT NULL,
    fitness_class_id             BIGINT       NOT NULL,
    sessions_conducted           INT          NOT NULL DEFAULT 0,
    total_scheduled_capacity     INT          NOT NULL DEFAULT 0,
    total_bookings               INT          NOT NULL DEFAULT 0,
    cancelled_bookings           INT          NOT NULL DEFAULT 0,
    attended_count               INT          NOT NULL DEFAULT 0,
    no_show_count                INT          NOT NULL DEFAULT 0,
    fill_rate_pct                NUMERIC(6,2) NOT NULL DEFAULT 0.00,
    attendance_conversion_pct    NUMERIC(6,2) NOT NULL DEFAULT 0.00,
    last_synced_at               TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    PRIMARY KEY (metric_date, location_id, fitness_class_id)
);

CREATE INDEX idx_cls_att_date ON class_attendance_summary (metric_date);
CREATE INDEX idx_cls_att_loc_date ON class_attendance_summary (location_id, metric_date DESC);

CREATE TABLE studio_utilization_summary (
    metric_date                       DATE         NOT NULL,
    location_id                       BIGINT       NOT NULL,
    total_studio_capacity             INT          NOT NULL DEFAULT 0,
    gym_floor_checkins                INT          NOT NULL DEFAULT 0,
    class_checkins                    INT          NOT NULL DEFAULT 0,
    total_unique_visitors             INT          NOT NULL DEFAULT 0,
    peak_hour_ist                     SMALLINT,
    peak_hour_checkins                INT          NOT NULL DEFAULT 0,
    daily_capacity_utilization_pct    NUMERIC(6,2) NOT NULL DEFAULT 0.00,
    last_synced_at                    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    PRIMARY KEY (metric_date, location_id)
);

CREATE INDEX idx_studio_util_loc_date ON studio_utilization_summary (location_id, metric_date DESC);

-- -----------------------------------------------------------------------------
-- 3. ETL Synchronization Metadata & Automated Consistency Audit Tables
-- -----------------------------------------------------------------------------

CREATE TABLE etl_sync_checkpoint (
    pipeline_name      VARCHAR(60) PRIMARY KEY,
    last_watermark_ts  TIMESTAMPTZ NOT NULL,
    last_watermark_id  BIGINT      NOT NULL DEFAULT 0,
    last_run_status    VARCHAR(20) NOT NULL DEFAULT 'NEVER_RUN',
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_ckpt_status CHECK (last_run_status IN ('NEVER_RUN', 'SUCCESS', 'NO_OP', 'FAILED'))
);

INSERT INTO etl_sync_checkpoint (pipeline_name, last_watermark_ts, last_watermark_id, last_run_status) VALUES
    ('DIMENSIONS',           '1970-01-01T00:00:00Z', 0, 'NEVER_RUN'),
    ('REVENUE_PAYMENTS',     '1970-01-01T00:00:00Z', 0, 'NEVER_RUN'),
    ('REVENUE_REFUNDS',      '1970-01-01T00:00:00Z', 0, 'NEVER_RUN'),
    ('MEMBERSHIP_LIFECYCLE', '1970-01-01T00:00:00Z', 0, 'NEVER_RUN'),
    ('CLASS_ATTENDANCE',     '1970-01-01T00:00:00Z', 0, 'NEVER_RUN'),
    ('STUDIO_UTILIZATION',   '1970-01-01T00:00:00Z', 0, 'NEVER_RUN');

CREATE TABLE etl_sync_run_log (
    run_id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    pipeline_name        VARCHAR(60) NOT NULL,
    started_at           TIMESTAMPTZ NOT NULL,
    finished_at          TIMESTAMPTZ,
    status               VARCHAR(20) NOT NULL,
    source_rows_scanned  INT         NOT NULL DEFAULT 0,
    dirty_buckets_count  INT         NOT NULL DEFAULT 0,
    rows_upserted        INT         NOT NULL DEFAULT 0,
    error_message        TEXT,
    duration_ms          BIGINT      NOT NULL DEFAULT 0,
    CONSTRAINT chk_run_status CHECK (status IN ('RUNNING', 'SUCCESS', 'NO_OP', 'FAILED'))
);

CREATE INDEX idx_etl_run_pipeline_started ON etl_sync_run_log (pipeline_name, started_at DESC);

CREATE TABLE etl_failed_batches (
    failure_id       BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    pipeline_name    VARCHAR(60) NOT NULL,
    bucket_key_json  TEXT        NOT NULL,
    error_detail     TEXT        NOT NULL,
    retry_count      INT         NOT NULL DEFAULT 0,
    next_retry_at    TIMESTAMPTZ,
    resolved         BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    resolved_at      TIMESTAMPTZ
);

CREATE INDEX idx_etl_failed_unresolved ON etl_failed_batches (resolved, next_retry_at);

CREATE TABLE consistency_check_log (
    check_id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    checked_at          TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    domain_name         VARCHAR(40)   NOT NULL,
    window_start_date   DATE          NOT NULL,
    window_end_date     DATE          NOT NULL,
    oltp_control_value  NUMERIC(14,2) NOT NULL,
    olap_control_value  NUMERIC(14,2) NOT NULL,
    discrepancy_count   INT           NOT NULL DEFAULT 0,
    drift_detected      BOOLEAN       NOT NULL DEFAULT FALSE,
    details_json        TEXT,
    remediation_status  VARCHAR(25)   NOT NULL DEFAULT 'NONE',
    CONSTRAINT chk_recon_remediation CHECK (remediation_status IN ('NONE', 'AUTO_HEALED', 'REQUIRES_ATTENTION', 'FAILED'))
);

CREATE INDEX idx_consistency_checked_at ON consistency_check_log (checked_at DESC);
