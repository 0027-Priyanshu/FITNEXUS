#!/usr/bin/env bash
set -euo pipefail

# ==============================================================================
# FITNEXUS Phase 3 Reproducible k6 Benchmark Runner
#
# Prerequisites before running:
#   1. Copy backend/.env.example -> backend/.env and configure PostgreSQL creds.
#   2. Build the backend executable JAR:
#        (cd backend && ./gradlew bootJar)
#   3. Create pre-benchmark clean database snapshots in DUMP_DIR (default:
#      ./performance/dumps) so each benchmark phase starts from identical data:
#        pg_dump -Fc -h localhost -p 5433 -U "$FITNEXUS_TX_DB_USERNAME" \
#          fitnexus_transactional > performance/dumps/tx_prebench.dump
#        pg_dump -Fc -h localhost -p 5433 -U "$FITNEXUS_RPT_DB_USERNAME" \
#          fitnexus_reporting > performance/dumps/rpt_prebench.dump
#   4. Ensure Java 21, psql, pg_restore, curl, and k6 are available on PATH
#      (or override via JAVA_BIN, PSQL_BIN, PG_RESTORE_BIN, K6_BIN, DUMP_DIR).
#
# Optional environment overrides:
#   FITNEXUS_BENCHMARK_JAR       Path to Spring Boot executable JAR
#   FITNEXUS_BENCHMARK_DUMP_DIR  Directory containing tx_prebench.dump & rpt_prebench.dump
#   FITNEXUS_BENCHMARK_DB_HOST   PostgreSQL host (default: parsed from .env or localhost)
#   FITNEXUS_BENCHMARK_DB_PORT   PostgreSQL port (default: parsed from .env or 5432)
#   JAVA_BIN / PSQL_BIN / PG_RESTORE_BIN / K6_BIN
# ==============================================================================

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
BACKEND_DIR="$ROOT_DIR/backend"
ENV_FILE="$BACKEND_DIR/.env"
DUMP_DIR="${FITNEXUS_BENCHMARK_DUMP_DIR:-$SCRIPT_DIR/dumps}"
BASELINE_OUT="$SCRIPT_DIR/results/baseline"
OPTIMIZED_OUT="$SCRIPT_DIR/results/optimized"

err() {
  printf '[BENCH ERROR] %s\n' "$*" >&2
}

require_cmd() {
  local name="$1"
  local resolved="$2"
  if [[ -z "$resolved" || ! -x "$resolved" ]]; then
    err "Required executable '$name' not found. Ensure '$name' is on PATH or set its *_BIN override."
    exit 1
  fi
}

if [[ ! -f "$ENV_FILE" ]]; then
  err "Missing $ENV_FILE. Copy backend/.env.example to backend/.env and configure your local database credentials."
  exit 1
fi

set -a
# shellcheck source=/dev/null
source "$ENV_FILE"
set +a

resolve_java_bin() {
  if [[ -n "${JAVA_BIN:-}" ]]; then
    printf '%s\n' "$JAVA_BIN"
  elif [[ -n "${JAVA_HOME:-}" && -x "${JAVA_HOME}/bin/java" ]]; then
    printf '%s\n' "${JAVA_HOME}/bin/java"
  elif [[ -x "/usr/libexec/java_home" ]] && /usr/libexec/java_home -v 21 >/dev/null 2>&1; then
    printf '%s/bin/java\n' "$(/usr/libexec/java_home -v 21)"
  else
    command -v java || true
  fi
}

resolve_jar_path() {
  if [[ -n "${FITNEXUS_BENCHMARK_JAR:-}" ]]; then
    printf '%s\n' "$FITNEXUS_BENCHMARK_JAR"
    return
  fi
  local default_jar="$BACKEND_DIR/build/libs/fitnexus-backend-0.1.0-SNAPSHOT.jar"
  if [[ -f "$default_jar" ]]; then
    printf '%s\n' "$default_jar"
    return
  fi
  find "$BACKEND_DIR/build/libs" -maxdepth 1 -name 'fitnexus-backend-*.jar' ! -name '*-plain.jar' 2>/dev/null | head -n 1 || true
}

parse_jdbc_host() {
  local url="$1"
  if [[ "$url" =~ ^jdbc:postgresql://([^:/?]+) ]]; then
    printf '%s\n' "${BASH_REMATCH[1]}"
  else
    printf 'localhost\n'
  fi
}

parse_jdbc_port() {
  local url="$1"
  if [[ "$url" =~ ^jdbc:postgresql://[^:/?]+:([0-9]+) ]]; then
    printf '%s\n' "${BASH_REMATCH[1]}"
  else
    printf '5432\n'
  fi
}

JAVA_BIN="$(resolve_java_bin)"
PSQL_BIN="${PSQL_BIN:-$(command -v psql || true)}"
PG_RESTORE_BIN="${PG_RESTORE_BIN:-$(command -v pg_restore || true)}"
K6_BIN="${K6_BIN:-$(command -v k6 || true)}"
CURL_BIN="${CURL_BIN:-$(command -v curl || true)}"
JAR_PATH="$(resolve_jar_path)"

require_cmd "java" "$JAVA_BIN"
require_cmd "psql" "$PSQL_BIN"
require_cmd "pg_restore" "$PG_RESTORE_BIN"
require_cmd "k6" "$K6_BIN"
require_cmd "curl" "$CURL_BIN"

if [[ -z "$JAR_PATH" || ! -f "$JAR_PATH" ]]; then
  err "Backend JAR not found. Build it first with: (cd \"$BACKEND_DIR\" && ./gradlew bootJar)"
  exit 1
fi

if [[ ! -f "$DUMP_DIR/tx_prebench.dump" || ! -f "$DUMP_DIR/rpt_prebench.dump" ]]; then
  err "Missing pre-benchmark snapshots in $DUMP_DIR."
  err "Expected: $DUMP_DIR/tx_prebench.dump and $DUMP_DIR/rpt_prebench.dump"
  err "Create them via pg_dump -Fc or set FITNEXUS_BENCHMARK_DUMP_DIR to your snapshot directory."
  exit 1
fi

SERVER_PORT="${SERVER_PORT:-8080}"
TX_DB_HOST="${FITNEXUS_BENCHMARK_DB_HOST:-$(parse_jdbc_host "${FITNEXUS_TX_DB_URL:-}")}"
TX_DB_PORT="${FITNEXUS_BENCHMARK_DB_PORT:-$(parse_jdbc_port "${FITNEXUS_TX_DB_URL:-}")}"
RPT_DB_HOST="${FITNEXUS_BENCHMARK_DB_HOST:-$(parse_jdbc_host "${FITNEXUS_RPT_DB_URL:-}")}"
RPT_DB_PORT="${FITNEXUS_BENCHMARK_DB_PORT:-$(parse_jdbc_port "${FITNEXUS_RPT_DB_URL:-}")}"

export FITNEXUS_ETL_ENABLED=false
export FITNEXUS_CONSISTENCY_CHECK_ENABLED=false

mkdir -p "$BASELINE_OUT" "$OPTIMIZED_OUT"

SERVER_PID=""
cleanup() {
  if [[ -n "$SERVER_PID" ]] && kill -0 "$SERVER_PID" 2>/dev/null; then
    kill "$SERVER_PID" 2>/dev/null || true
    wait "$SERVER_PID" 2>/dev/null || true
  fi
}
trap cleanup EXIT

restore_dbs() {
  echo "[DB] Restoring clean pre-benchmark snapshots from $DUMP_DIR..."
  PGPASSWORD="$FITNEXUS_TX_DB_PASSWORD" "$PG_RESTORE_BIN" --clean --if-exists --no-owner --no-privileges \
    -h "$TX_DB_HOST" -p "$TX_DB_PORT" -U "$FITNEXUS_TX_DB_USERNAME" -d fitnexus_transactional "$DUMP_DIR/tx_prebench.dump" >/dev/null 2>&1
  PGPASSWORD="$FITNEXUS_RPT_DB_PASSWORD" "$PG_RESTORE_BIN" --clean --if-exists --no-owner --no-privileges \
    -h "$RPT_DB_HOST" -p "$RPT_DB_PORT" -U "$FITNEXUS_RPT_DB_USERNAME" -d fitnexus_reporting "$DUMP_DIR/rpt_prebench.dump" >/dev/null 2>&1
  PGPASSWORD="$FITNEXUS_TX_DB_PASSWORD" "$PSQL_BIN" -h "$TX_DB_HOST" -p "$TX_DB_PORT" -U "$FITNEXUS_TX_DB_USERNAME" -d fitnexus_transactional -c "ANALYZE;" >/dev/null
  PGPASSWORD="$FITNEXUS_RPT_DB_PASSWORD" "$PSQL_BIN" -h "$RPT_DB_HOST" -p "$RPT_DB_PORT" -U "$FITNEXUS_RPT_DB_USERNAME" -d fitnexus_reporting -c "ANALYZE;" >/dev/null
}

start_server() {
  local profiles="$1"
  local log_file="$2"
  export SPRING_PROFILES_ACTIVE="$profiles"
  "$JAVA_BIN" -Xms512m -Xmx1024m -jar "$JAR_PATH" > "$log_file" 2>&1 &
  SERVER_PID=$!
  echo "[APP] Starting Spring Boot ($profiles) PID=$SERVER_PID..."
  for i in $(seq 1 40); do
    if "$CURL_BIN" -sf "http://localhost:${SERVER_PORT}/actuator/health" >/dev/null 2>&1; then
      echo "[APP] Ready on port ${SERVER_PORT}."
      return 0
    fi
    sleep 0.5
  done
  err "Spring Boot failed to become healthy on port ${SERVER_PORT}. See $log_file"
  exit 1
}

stop_server() {
  if [[ -n "$SERVER_PID" ]] && kill -0 "$SERVER_PID" 2>/dev/null; then
    echo "[APP] Stopping PID=$SERVER_PID..."
    kill "$SERVER_PID"
    wait "$SERVER_PID" 2>/dev/null || true
    SERVER_PID=""
  fi
}

capture_metrics() {
  local out_file="$1"
  local label="$2"
  {
    echo "=== $label ($(date -u '+%Y-%m-%dT%H:%M:%SZ')) ==="
    echo "--- JVM & Postgres Process Stats (ps) ---"
    ps -eo pid,pcpu,pmem,rss,comm | grep -E "java|postgres" | grep -v grep || true
    echo "--- Actuator System & HikariCP Metrics ---"
    for metric in process.cpu.usage jvm.memory.used; do
      echo "[$metric]"
      "$CURL_BIN" -s "http://localhost:${SERVER_PORT}/actuator/metrics/$metric" || true
      echo ""
    done
    for pool in fitnexus-tx-pool fitnexus-rpt-pool; do
      for metric in \
        hikaricp.connections.active \
        hikaricp.connections.idle \
        hikaricp.connections.pending \
        hikaricp.connections.acquire \
        hikaricp.connections.usage; do
        echo "[$metric | pool=$pool]"
        "$CURL_BIN" -s "http://localhost:${SERVER_PORT}/actuator/metrics/$metric?tag=pool:$pool" || true
        echo ""
      done
    done
    echo "--- pg_stat_database ---"
    PGPASSWORD="$FITNEXUS_TX_DB_PASSWORD" "$PSQL_BIN" -h "$TX_DB_HOST" -p "$TX_DB_PORT" -U "$FITNEXUS_TX_DB_USERNAME" -d fitnexus_transactional \
      -c "SELECT datname, numbackends, xact_commit, xact_rollback, blks_read, blks_hit, tup_returned, tup_fetched, tup_inserted, blk_read_time, blk_write_time FROM pg_stat_database WHERE datname IN ('fitnexus_transactional', 'fitnexus_reporting');"
  } >> "$out_file"
}

warmup() {
  local prefix="$1"
  echo "[WARMUP] Warming up $prefix..."
  for i in $(seq 1 10); do
    "$CURL_BIN" -sf "http://localhost:${SERVER_PORT}${prefix}/revenue?startDate=2026-06-07&endDate=2026-12-07&groupBy=MONTH" >/dev/null
    "$CURL_BIN" -sf "http://localhost:${SERVER_PORT}${prefix}/memberships?startDate=2026-06-07&endDate=2026-12-07" >/dev/null
    "$CURL_BIN" -sf "http://localhost:${SERVER_PORT}${prefix}/attendance?startDate=2026-06-07&endDate=2026-12-07" >/dev/null
  done
}

# ==============================================================================
# PHASE A: BASELINE BENCHMARKS (OLTP live queries under 'local,benchmark')
# ==============================================================================
rm -f "$BASELINE_OUT/system_metrics.txt" "$OPTIMIZED_OUT/system_metrics.txt"
restore_dbs
start_server "local,benchmark" "$BASELINE_OUT/server.log"
warmup "/api/v1/benchmark/baseline"

echo "[BENCH] 1/7 Baseline Reporting (01_baseline_reporting.js)..."
BASE_URL="http://localhost:${SERVER_PORT}" "$K6_BIN" run --summary-export="$BASELINE_OUT/reporting_summary.json" \
  "$SCRIPT_DIR/k6/01_baseline_reporting.js" | tee "$BASELINE_OUT/reporting_stdout.txt"
capture_metrics "$BASELINE_OUT/system_metrics.txt" "After Baseline Reporting"

echo "[BENCH] 2/7 Transactional-Only Workload (03_transactional_workload.js)..."
BASE_URL="http://localhost:${SERVER_PORT}" "$K6_BIN" run --summary-export="$BASELINE_OUT/transactional_summary.json" \
  "$SCRIPT_DIR/k6/03_transactional_workload.js" | tee "$BASELINE_OUT/transactional_stdout.txt"
capture_metrics "$BASELINE_OUT/system_metrics.txt" "After Transactional Only"

stop_server
restore_dbs
start_server "local,benchmark" "$BASELINE_OUT/server_mixed.log"
warmup "/api/v1/benchmark/baseline"

echo "[BENCH] 3/7 Baseline Mixed Workload (04_mixed_workload.js TARGET_MODE=baseline)..."
BASE_URL="http://localhost:${SERVER_PORT}" "$K6_BIN" run -e TARGET_MODE=baseline --summary-export="$BASELINE_OUT/mixed_summary.json" \
  "$SCRIPT_DIR/k6/04_mixed_workload.js" | tee "$BASELINE_OUT/mixed_stdout.txt"
capture_metrics "$BASELINE_OUT/system_metrics.txt" "After Baseline Mixed"

echo "[BENCH] 4/7 Baseline Stress Test (05_stress_test.js TARGET_MODE=baseline)..."
BASE_URL="http://localhost:${SERVER_PORT}" "$K6_BIN" run -e TARGET_MODE=baseline --summary-export="$BASELINE_OUT/stress_summary.json" \
  "$SCRIPT_DIR/k6/05_stress_test.js" | tee "$BASELINE_OUT/stress_stdout.txt"
capture_metrics "$BASELINE_OUT/system_metrics.txt" "After Baseline Stress"

stop_server

# ==============================================================================
# PHASE B: OPTIMIZED BENCHMARKS (Isolated OLAP read model under 'local')
# ==============================================================================
restore_dbs
start_server "local" "$OPTIMIZED_OUT/server.log"
warmup "/api/v1/reports"

echo "[BENCH] 5/7 Optimized Reporting (02_optimized_reporting.js)..."
BASE_URL="http://localhost:${SERVER_PORT}" "$K6_BIN" run --summary-export="$OPTIMIZED_OUT/reporting_summary.json" \
  "$SCRIPT_DIR/k6/02_optimized_reporting.js" | tee "$OPTIMIZED_OUT/reporting_stdout.txt"
capture_metrics "$OPTIMIZED_OUT/system_metrics.txt" "After Optimized Reporting"

echo "[BENCH] 6/7 Optimized Mixed Workload (04_mixed_workload.js TARGET_MODE=optimized)..."
BASE_URL="http://localhost:${SERVER_PORT}" "$K6_BIN" run -e TARGET_MODE=optimized --summary-export="$OPTIMIZED_OUT/mixed_summary.json" \
  "$SCRIPT_DIR/k6/04_mixed_workload.js" | tee "$OPTIMIZED_OUT/mixed_stdout.txt"
capture_metrics "$OPTIMIZED_OUT/system_metrics.txt" "After Optimized Mixed"

echo "[BENCH] 7/7 Optimized Stress Test (05_stress_test.js TARGET_MODE=optimized)..."
BASE_URL="http://localhost:${SERVER_PORT}" "$K6_BIN" run -e TARGET_MODE=optimized --summary-export="$OPTIMIZED_OUT/stress_summary.json" \
  "$SCRIPT_DIR/k6/05_stress_test.js" | tee "$OPTIMIZED_OUT/stress_stdout.txt"
capture_metrics "$OPTIMIZED_OUT/system_metrics.txt" "After Optimized Stress"

stop_server
restore_dbs
echo "[DONE] All 7 k6 benchmark suites completed cleanly and DBs restored."
