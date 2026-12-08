# FITNEXUS — Fitness Business Intelligence & Reporting Platform

**FITNEXUS** is an owner-facing Business Intelligence (BI) and operational reporting platform—comprising a **Java 21 / Spring Boot `3.5.16` backend**, **two physically isolated PostgreSQL 16 databases**, and a **5-screen Android BI companion app**—built for multi-location chains of gyms and yoga studios across India.

Its core engineering principle is **strict OLTP/OLAP workload isolation**: live front-desk check-ins, bookings, subscriptions, and INR payments write to `fitnexus_transactional`, while an incremental dirty-bucket ETL engine keeps a separate `fitnexus_reporting` read model synchronized so heavy multi-month BI queries never degrade live operational latency.

---

## Architecture Highlights

```text
Front-Desk / Ops Writes ──▶ Spring Boot JPA ──▶ fitnexus_transactional (10 OLTP tables, tx-pool max=10)
                                                       │
                             6 Incremental ETL Pipelines (120s lookback + pg_try_advisory_xact_lock)
                                                       ▼
Android BI App (:app)  ──▶ Spring JDBC APIs ──▶ fitnexus_reporting (4 dims + 6 summaries, rpt-pool max=15)
  (Retrofit + LiveData)                         └── Automated 4-Domain Consistency Checker & Auto-Heal
```

- **Strict OLTP/OLAP Separation:** Zero reporting queries hit `fitnexus_transactional`; BI endpoints query `fitnexus_reporting` exclusively via `NamedParameterJdbcTemplate` (zero member PII in the reporting store).
- **Option A Attendance Rule:** `GYM_FLOOR` walk-ins work without a reservation (`scheduleId = null`), whereas `CLASS_SESSION` check-ins lock an existing `BOOKED` row in `class_bookings` (`PESSIMISTIC_WRITE`) and transition `BOOKED -> ATTENDED` atomically alongside physical `AttendanceRecord` creation.
- **India Localization End-to-End:** `INR (₹)` with `BigDecimal` (`HALF_UP`), Indian 2-2-3 digit grouping and lakh/crore compaction, `Asia/Kolkata` (`IST`) business dates (`DD/MM/YYYY`), and Indian Financial Year (`Apr–Mar`) calendar dimensions.
- **Zero Cloud/Docker/Kafka Dependencies:** Runs natively on macOS/Linux with Java 21, Gradle, and local PostgreSQL 16.

---

## Android BI Companion App (`app/`)

The `:app` module (`com.example.fitnexus`, `minSdk 24`, `compileSdk/targetSdk 37`) connects to the backend (`http://10.0.2.2:8080/` on Android Emulator) across **5 Material 3 screens**:

1. **Dashboard:** Emerald Net Revenue INR hero card, Active Members / MRR / Churn / Studio Utilization KPIs, `7D`/`30D`/`90D`/`6M` + custom date presets, branch filter, and interactive Net/Gross trend chart.
2. **Revenue:** `Month` / `Day` / `Branch` (`groupBy=LOCATION`) analytics, summary KPIs, and period/studio breakdowns.
3. **Members:** `MRR` & explicit `Churn Rate` formula, stacked Active/Expired/Paused bar, lifecycle metrics, and branch rankings.
4. **Attendance:** `All` / `Gym` / `Yoga` category filters, utilization & booking-conversion KPIs, booking funnel bar, and per-studio/class breakdowns.
5. **Sync:** Live ETL pipeline health (`HEALTHY` / `DEGRADED`), **Trigger ETL Sync** & **Verify Consistency** controls, 6 checkpoint rows, audit history, and runtime **Edit URL** / offline recovery overlay.

### Verified Emulator Screenshots

| Dashboard (Light) | Revenue | Memberships | Attendance |
| :---: | :---: | :---: | :---: |
| ![Dashboard Light](docs/testing/evidence/bi_01_dashboard_light.png) | ![Revenue](docs/testing/evidence/bi_02_revenue.png) | ![Memberships](docs/testing/evidence/bi_03_memberships.png) | ![Attendance](docs/testing/evidence/bi_04_attendance.png) |

| Sync & Consistency | Offline Recovery | Dashboard (Dark) |
| :---: | :---: | :---: |
| ![Sync Status](docs/testing/evidence/bi_05_sync_status.png) | ![Offline Recovery](docs/testing/evidence/bi_06_offline_state.png) | ![Dashboard Dark](docs/testing/evidence/bi_07_dashboard_dark.png) |

---

## Verified Performance & Reliability Metrics

- **Reporting-Only Load (`k6`, 50 VUs):** `p95` latency dropped **91.06%** from `389.97 ms` (OLTP baseline) to **`34.85 ms`** (**11.19x** faster).
- **Mixed Operational + Reporting Load (`k6`, 20 TX + 35 RPT VUs):** Front-desk operational `p95` latency improved **98.18%** from `608.62 ms` to **`11.07 ms`** (**55.00x** faster), lifting combined throughput **4.50x** (`125.90` -> `566.07 req/s`).
- **100-VU Stress Test:** `0.00%` error rate, **`407.68 req/s`** sustained at **`132.97 ms` `p95`** on `fitnexus_reporting` with zero reporting queries touching `fitnexus-tx-pool`.
- **PostgreSQL `EXPLAIN (ANALYZE, BUFFERS)`:** Attendance report execution dropped **96.72%** (`32.781 ms` / `1,166` buffer hits -> **`1.076 ms`** / `52` buffer hits).
- **4-Domain Zero-Drift Reconciliation:** `REVENUE`, `MEMBERSHIP_STATUS`, `MEMBERSHIP_LIFECYCLE`, and `BOOKINGS_AND_ATTENDANCE` match `fitnexus_transactional` to `0.00 INR` and `0` row drift across the `72,460`-row seeded dataset.
- **Automated Test Suites:**
  - **Backend (`backend/`):** **`40/40`** passing (`21` unit tests + `19` real PostgreSQL 16 integration tests across `11` classes, including Option A concurrency and fault-injection tests).
  - **Android (`app/`):** **`9/9`** JVM unit tests (`3` classes) + **`2/2`** Android instrumented UI tests (`Medium_Phone_API_36.1`).

---

## Local Setup & Quick Start

### 1. Prerequisites
- **Java 21** (Eclipse Temurin `21` recommended for the backend; Android Studio / JDK for `:app`)
- **PostgreSQL 16+** running locally
- **Android Studio + Android Emulator** (API `24+`) to run the mobile client

> **PostgreSQL Port (`5432` vs `5433`) Note:** Standard PostgreSQL listens on `5432`, and [`backend/.env.example`](backend/.env.example) / [`application-local.yml`](backend/src/main/resources/application-local.yml) default to `5432`. On macOS setups where another PostgreSQL version occupies `5432`, [`application-test.yml`](backend/src/test/resources/application-test.yml) defaults to `5433` unless `FITNEXUS_TEST_TX_DB_URL` / `FITNEXUS_TEST_RPT_DB_URL` are explicitly set.

### 2. Create Local PostgreSQL Databases & Roles

```sql
CREATE USER fitnexus_tx_user WITH PASSWORD 'your_local_tx_password';
CREATE DATABASE fitnexus_transactional OWNER fitnexus_tx_user;
CREATE DATABASE fitnexus_transactional_test OWNER fitnexus_tx_user;

CREATE USER fitnexus_rpt_user WITH PASSWORD 'your_local_rpt_password';
CREATE DATABASE fitnexus_reporting OWNER fitnexus_rpt_user;
CREATE DATABASE fitnexus_reporting_test OWNER fitnexus_rpt_user;
```

### 3. Configure Backend Environment Variables

```bash
cd backend
cp .env.example .env
# Edit backend/.env with your local PostgreSQL URLs (5432 or 5433) and passwords (never commit .env)
```

### 4. One-Click Android Studio Run (Recommended)

1. Open the repository root in **Android Studio** and select an Android Emulator (`http://10.0.2.2:8080/` is preconfigured in debug builds via [`app/src/debug/res/xml/network_security_config.xml`](app/src/debug/res/xml/network_security_config.xml), while release builds enforce `cleartextTrafficPermitted="false"` in [`app/src/main/res/xml/network_security_config.xml`](app/src/main/res/xml/network_security_config.xml)).
2. Select the **`app`** run configuration and click **▶ Run**.
3. The shared Gradle task `startFitnexusLocalBackend` executes [`scripts/dev/start-fitnexus-local.sh`](scripts/dev/start-fitnexus-local.sh) to verify/start local PostgreSQL (auto-starts Homebrew PostgreSQL on macOS), start `fitnexus-backend` on port `8080`, poll `/actuator/health` until `UP`, and launch `:app`.
4. To populate deterministic sample data (`72,460` rows) and sync the reporting DB on a fresh database:
   ```bash
   curl -X POST http://localhost:8080/api/v1/admin/seed/run
   curl -X POST http://localhost:8080/api/v1/admin/sync/trigger
   ```

*(You can also run the backend standalone from `backend/`: `set -a && source .env && set +a && ./gradlew bootRun`. Swagger UI is available at `http://localhost:8080/swagger-ui.html`.)*

---

## Running Tests

### Android Build & Unit Tests
```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest --console=plain
```

### Backend Unit Tests (Zero DB Required)
```bash
cd backend
./gradlew test --no-daemon
```
*(When `FITNEXUS_TEST_TX_DB_PASSWORD` is unset, all `21` unit tests run and pass while the `19` PostgreSQL integration tests are cleanly skipped.)*

### Full Backend Unit + Real PostgreSQL Integration Suite (`40/40`)
```bash
cd backend
FITNEXUS_TEST_TX_DB_URL=jdbc:postgresql://localhost:5433/fitnexus_transactional_test \
FITNEXUS_TEST_TX_DB_USERNAME=fitnexus_tx_user \
FITNEXUS_TEST_TX_DB_PASSWORD=your_local_tx_password \
FITNEXUS_TEST_RPT_DB_URL=jdbc:postgresql://localhost:5433/fitnexus_reporting_test \
FITNEXUS_TEST_RPT_DB_USERNAME=fitnexus_rpt_user \
FITNEXUS_TEST_RPT_DB_PASSWORD=your_local_rpt_password \
./gradlew clean test --no-daemon
```

---

## Reproducing Phase 3 `k6` Benchmarks

Benchmark scripts live under [`performance/k6/`](performance/k6/) with frozen baseline/optimized artifacts under [`performance/results/`](performance/results/). To rerun via [`performance/run_benchmarks.sh`](performance/run_benchmarks.sh):

1. Ensure `java` (JDK 21), `psql`, `pg_restore`, `curl`, and `k6` are installed on `PATH` (or override via `JAVA_BIN`, `PSQL_BIN`, `PG_RESTORE_BIN`, `K6_BIN`).
2. Configure `backend/.env` and build the Spring Boot fat JAR: `(cd backend && ./gradlew bootJar)`.
3. Export clean seeded pre-benchmark dumps into `performance/dumps/` (or set `FITNEXUS_BENCHMARK_DUMP_DIR`):
   ```bash
   mkdir -p performance/dumps
   pg_dump -Fc -h localhost -p 5433 -U fitnexus_tx_user fitnexus_transactional > performance/dumps/tx_prebench.dump
   pg_dump -Fc -h localhost -p 5433 -U fitnexus_rpt_user fitnexus_reporting > performance/dumps/rpt_prebench.dump
   ```
4. Execute `./performance/run_benchmarks.sh`.

---

## Security & Scope Note

`spring-boot-starter-security` is intentionally omitted for local development, demonstration, and automated `k6` benchmarking; `/api/v1/operations/*`, `/api/v1/reports/*`, `/api/v1/admin/*`, and `/actuator/*` are currently unauthenticated. Do not expose this server publicly without adding JWT/RBAC authentication and restricting Actuator/Swagger access.

---

## Repository Layout

- [`app/`](app/) — Android BI companion application (`com.example.fitnexus`, 5 screens, custom charts, `9` unit + `2` instrumented tests).
- [`backend/`](backend/) — Java 21 + Spring Boot `3.5.16` modular monolith, Flyway migrations (`V1`/`V2`), ETL engine, consistency checker, and `40` automated tests.
- [`scripts/dev/start-fitnexus-local.sh`](scripts/dev/start-fitnexus-local.sh) — Idempotent local PostgreSQL + Spring Boot startup script for One-Click Android Studio Run.
- [`performance/`](performance/) — `k6` scripts (`performance/k6/`), portable runner (`performance/run_benchmarks.sh`), and saved benchmark metrics (`performance/results/`).
- `docs/testing/evidence/` — Android BI UI screenshots (`bi_01..bi_07*.png`) embedded above.
