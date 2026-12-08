-- =============================================================================
-- FITNEXUS — Primary Transactional Database Schema (fitnexus_transactional)
-- Source of truth for multi-location gyms & yoga studios (INR / TIMESTAMPTZ)
-- =============================================================================

-- 1. Gym & Yoga Studio Locations
CREATE TABLE locations (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code            VARCHAR(20)  NOT NULL,
    name            VARCHAR(120) NOT NULL,
    studio_type     VARCHAR(30)  NOT NULL,
    city            VARCHAR(80)  NOT NULL,
    state           VARCHAR(80)  NOT NULL,
    pincode         VARCHAR(10)  NOT NULL,
    timezone        VARCHAR(50)  NOT NULL DEFAULT 'Asia/Kolkata',
    total_capacity  INT          NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    version         BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uk_locations_code UNIQUE (code),
    CONSTRAINT chk_locations_type CHECK (studio_type IN ('GYM', 'YOGA_STUDIO', 'HYBRID')),
    CONSTRAINT chk_locations_capacity CHECK (total_capacity > 0),
    CONSTRAINT chk_locations_status CHECK (status IN ('ACTIVE', 'MAINTENANCE', 'CLOSED'))
);

CREATE INDEX idx_locations_status ON locations (status);
CREATE INDEX idx_locations_updated_id ON locations (updated_at, id);

-- 2. Members Registry
CREATE TABLE members (
    id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    home_location_id  BIGINT       NOT NULL REFERENCES locations (id),
    member_code       VARCHAR(30)  NOT NULL,
    full_name         VARCHAR(150) NOT NULL,
    email             VARCHAR(150) NOT NULL,
    phone             VARCHAR(20)  NOT NULL,
    gender            VARCHAR(20),
    date_of_birth     DATE,
    status            VARCHAR(20)  NOT NULL,
    joined_date       DATE         NOT NULL,
    is_deleted        BOOLEAN      NOT NULL DEFAULT FALSE,
    deleted_at        TIMESTAMPTZ,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    version           BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uk_members_code UNIQUE (member_code),
    CONSTRAINT uk_members_email UNIQUE (email),
    CONSTRAINT chk_members_status CHECK (status IN ('ACTIVE', 'INACTIVE', 'SUSPENDED'))
);

CREATE INDEX idx_members_home_loc ON members (home_location_id);
CREATE INDEX idx_members_status ON members (status) WHERE is_deleted = FALSE;
CREATE INDEX idx_members_updated_id ON members (updated_at, id);

-- 3. Membership Plans
CREATE TABLE membership_plans (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    location_id     BIGINT        REFERENCES locations (id),
    plan_code       VARCHAR(30)   NOT NULL,
    name            VARCHAR(120)  NOT NULL,
    category        VARCHAR(30)   NOT NULL,
    duration_days   INT           NOT NULL,
    price_inr       NUMERIC(12,2) NOT NULL,
    gst_rate_pct    NUMERIC(5,2)  NOT NULL DEFAULT 18.00,
    is_active       BOOLEAN       NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    version         BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT uk_plans_code UNIQUE (plan_code),
    CONSTRAINT chk_plans_category CHECK (category IN ('GYM', 'YOGA', 'ALL_ACCESS', 'PT_ADDON')),
    CONSTRAINT chk_plans_duration CHECK (duration_days > 0),
    CONSTRAINT chk_plans_price CHECK (price_inr >= 0),
    CONSTRAINT chk_plans_gst CHECK (gst_rate_pct >= 0)
);

CREATE INDEX idx_plans_active ON membership_plans (is_active);
CREATE INDEX idx_plans_updated_id ON membership_plans (updated_at, id);

-- 4. Member Subscriptions
CREATE TABLE member_subscriptions (
    id                   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    member_id            BIGINT        NOT NULL REFERENCES members (id),
    plan_id              BIGINT        NOT NULL REFERENCES membership_plans (id),
    location_id          BIGINT        NOT NULL REFERENCES locations (id),
    subscription_code    VARCHAR(40)   NOT NULL,
    start_date           DATE          NOT NULL,
    end_date             DATE          NOT NULL,
    status               VARCHAR(25)   NOT NULL,
    auto_renew           BOOLEAN       NOT NULL DEFAULT FALSE,
    is_renewal           BOOLEAN       NOT NULL DEFAULT FALSE,
    cancelled_at         TIMESTAMPTZ,
    cancellation_reason  VARCHAR(255),
    agreed_price_inr     NUMERIC(12,2) NOT NULL,
    created_at           TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    updated_at           TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    version              BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT uk_subscriptions_code UNIQUE (subscription_code),
    CONSTRAINT chk_sub_dates CHECK (end_date >= start_date),
    CONSTRAINT chk_sub_status CHECK (status IN ('PENDING', 'ACTIVE', 'PAUSED', 'CANCELLED', 'EXPIRED')),
    CONSTRAINT chk_sub_price CHECK (agreed_price_inr >= 0)
);

CREATE INDEX idx_sub_loc_status_dates ON member_subscriptions (location_id, status, start_date, end_date);
CREATE INDEX idx_sub_member ON member_subscriptions (member_id);
CREATE INDEX idx_sub_end_date ON member_subscriptions (end_date) WHERE status = 'ACTIVE';
CREATE INDEX idx_sub_updated_id ON member_subscriptions (updated_at, id);

-- 5. Payments (INR)
CREATE TABLE payments (
    id                     BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    subscription_id        BIGINT        NOT NULL REFERENCES member_subscriptions (id),
    member_id              BIGINT        NOT NULL REFERENCES members (id),
    location_id            BIGINT        NOT NULL REFERENCES locations (id),
    payment_reference      VARCHAR(64)   NOT NULL,
    gross_amount_inr       NUMERIC(12,2) NOT NULL,
    tax_amount_inr         NUMERIC(12,2) NOT NULL DEFAULT 0.00,
    discount_amount_inr    NUMERIC(12,2) NOT NULL DEFAULT 0.00,
    net_paid_inr           NUMERIC(12,2) NOT NULL,
    payment_mode           VARCHAR(30)   NOT NULL,
    payment_status         VARCHAR(25)   NOT NULL,
    paid_at                TIMESTAMPTZ,
    business_date_ist      DATE          NOT NULL,
    reconciliation_status  VARCHAR(20)   NOT NULL DEFAULT 'PENDING',
    created_at             TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    updated_at             TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    version                BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT uk_payments_reference UNIQUE (payment_reference),
    CONSTRAINT chk_pay_gross CHECK (gross_amount_inr > 0),
    CONSTRAINT chk_pay_tax CHECK (tax_amount_inr >= 0),
    CONSTRAINT chk_pay_discount CHECK (discount_amount_inr >= 0),
    CONSTRAINT chk_pay_net CHECK (net_paid_inr >= 0),
    CONSTRAINT chk_pay_mode CHECK (payment_mode IN ('UPI', 'CARD', 'NET_BANKING', 'CASH')),
    CONSTRAINT chk_pay_status CHECK (payment_status IN ('INITIATED', 'CAPTURED', 'FAILED', 'PARTIALLY_REFUNDED', 'REFUNDED')),
    CONSTRAINT chk_pay_recon CHECK (reconciliation_status IN ('PENDING', 'RECONCILED', 'DISPUTED'))
);

CREATE INDEX idx_payments_loc_date_status ON payments (location_id, business_date_ist, payment_status);
CREATE INDEX idx_payments_sub ON payments (subscription_id);
CREATE INDEX idx_payments_updated_id ON payments (updated_at, id);

-- 6. Refunds (INR)
CREATE TABLE refunds (
    id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    payment_id         BIGINT        NOT NULL REFERENCES payments (id),
    location_id        BIGINT        NOT NULL REFERENCES locations (id),
    refund_reference   VARCHAR(64)   NOT NULL,
    refund_amount_inr  NUMERIC(12,2) NOT NULL,
    refund_status      VARCHAR(20)   NOT NULL,
    reason             VARCHAR(255)  NOT NULL,
    processed_at       TIMESTAMPTZ,
    business_date_ist  DATE          NOT NULL,
    created_at         TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    version            BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT uk_refunds_reference UNIQUE (refund_reference),
    CONSTRAINT chk_refund_amount CHECK (refund_amount_inr > 0),
    CONSTRAINT chk_refund_status CHECK (refund_status IN ('REQUESTED', 'PROCESSED', 'FAILED'))
);

CREATE INDEX idx_refunds_payment ON refunds (payment_id);
CREATE INDEX idx_refunds_loc_date_status ON refunds (location_id, business_date_ist, refund_status);
CREATE INDEX idx_refunds_updated_id ON refunds (updated_at, id);

-- 7. Fitness & Yoga Classes Catalog
CREATE TABLE fitness_classes (
    id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    location_id       BIGINT       NOT NULL REFERENCES locations (id),
    class_code        VARCHAR(30)  NOT NULL,
    title             VARCHAR(120) NOT NULL,
    category          VARCHAR(20)  NOT NULL,
    discipline        VARCHAR(40)  NOT NULL,
    duration_minutes  INT          NOT NULL,
    default_capacity  INT          NOT NULL,
    is_active         BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    version           BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uk_classes_code UNIQUE (class_code),
    CONSTRAINT chk_classes_category CHECK (category IN ('GYM', 'YOGA')),
    CONSTRAINT chk_classes_discipline CHECK (discipline IN ('HATHA_YOGA', 'VINYASA_YOGA', 'ASHTANGA_YOGA', 'PRANAYAMA', 'HIIT', 'STRENGTH', 'PILATES', 'SPIN')),
    CONSTRAINT chk_classes_duration CHECK (duration_minutes > 0),
    CONSTRAINT chk_classes_capacity CHECK (default_capacity > 0)
);

CREATE INDEX idx_classes_loc ON fitness_classes (location_id);
CREATE INDEX idx_classes_updated_id ON fitness_classes (updated_at, id);

-- 8. Class Schedules
CREATE TABLE class_schedules (
    id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    fitness_class_id  BIGINT       NOT NULL REFERENCES fitness_classes (id),
    location_id       BIGINT       NOT NULL REFERENCES locations (id),
    studio_room       VARCHAR(60)  NOT NULL,
    instructor_name   VARCHAR(100) NOT NULL,
    session_date_ist  DATE         NOT NULL,
    start_time_ist    TIMESTAMPTZ  NOT NULL,
    end_time_ist      TIMESTAMPTZ  NOT NULL,
    max_capacity      INT          NOT NULL,
    schedule_status   VARCHAR(20)  NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    version           BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT chk_sched_times CHECK (end_time_ist > start_time_ist),
    CONSTRAINT chk_sched_capacity CHECK (max_capacity > 0),
    CONSTRAINT chk_sched_status CHECK (schedule_status IN ('SCHEDULED', 'COMPLETED', 'CANCELLED'))
);

CREATE INDEX idx_sched_loc_date ON class_schedules (location_id, session_date_ist, schedule_status);
CREATE INDEX idx_sched_class ON class_schedules (fitness_class_id);
CREATE INDEX idx_sched_updated_id ON class_schedules (updated_at, id);

-- 9. Class Bookings
CREATE TABLE class_bookings (
    id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    schedule_id        BIGINT      NOT NULL REFERENCES class_schedules (id),
    member_id          BIGINT      NOT NULL REFERENCES members (id),
    location_id        BIGINT      NOT NULL REFERENCES locations (id),
    booking_status     VARCHAR(20) NOT NULL,
    booked_at          TIMESTAMPTZ NOT NULL,
    cancelled_at       TIMESTAMPTZ,
    business_date_ist  DATE        NOT NULL,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    version            BIGINT      NOT NULL DEFAULT 0,
    CONSTRAINT uk_booking_schedule_member UNIQUE (schedule_id, member_id),
    CONSTRAINT chk_booking_status CHECK (booking_status IN ('BOOKED', 'CANCELLED', 'ATTENDED', 'NO_SHOW'))
);

CREATE INDEX idx_bookings_loc_date ON class_bookings (location_id, business_date_ist, booking_status);
CREATE INDEX idx_bookings_member ON class_bookings (member_id);
CREATE INDEX idx_bookings_updated_id ON class_bookings (updated_at, id);

-- 10. Attendance Records
CREATE TABLE attendance_records (
    id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    member_id          BIGINT      NOT NULL REFERENCES members (id),
    location_id        BIGINT      NOT NULL REFERENCES locations (id),
    schedule_id        BIGINT      REFERENCES class_schedules (id),
    attendance_type    VARCHAR(20) NOT NULL,
    checkin_at         TIMESTAMPTZ NOT NULL,
    checkout_at        TIMESTAMPTZ,
    business_date_ist  DATE        NOT NULL,
    attendance_status  VARCHAR(20) NOT NULL DEFAULT 'CHECKED_IN',
    created_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    version            BIGINT      NOT NULL DEFAULT 0,
    CONSTRAINT chk_att_type CHECK (attendance_type IN ('CLASS_SESSION', 'GYM_FLOOR')),
    CONSTRAINT chk_att_status CHECK (attendance_status IN ('CHECKED_IN', 'CHECKED_OUT', 'VOIDED')),
    CONSTRAINT chk_att_sched_consistency CHECK (
        (attendance_type = 'CLASS_SESSION' AND schedule_id IS NOT NULL)
        OR (attendance_type = 'GYM_FLOOR' AND schedule_id IS NULL)
    )
);

CREATE UNIQUE INDEX uk_att_member_schedule_active
    ON attendance_records (member_id, schedule_id)
    WHERE schedule_id IS NOT NULL AND attendance_status <> 'VOIDED';

CREATE UNIQUE INDEX uk_att_member_floor_active
    ON attendance_records (member_id, location_id, business_date_ist)
    WHERE schedule_id IS NULL AND attendance_status = 'CHECKED_IN';

CREATE INDEX idx_att_loc_date ON attendance_records (location_id, business_date_ist, attendance_status);
CREATE INDEX idx_att_sched ON attendance_records (schedule_id);
CREATE INDEX idx_att_updated_id ON attendance_records (updated_at, id);
