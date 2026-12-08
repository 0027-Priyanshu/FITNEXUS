#!/usr/bin/env bash
set -euo pipefail

# ==============================================================================
# FITNEXUS Local Development Bootstrap
# Ensures local PostgreSQL and the Spring Boot backend (backend/) are running
# and healthy before Android Studio installs and launches the :app module.
# ==============================================================================

export PATH="/opt/homebrew/bin:/opt/homebrew/sbin:/opt/homebrew/opt/postgresql@16/bin:/opt/homebrew/opt/postgresql@15/bin:/usr/local/bin:/usr/local/sbin:/usr/local/opt/postgresql@16/bin:/usr/local/opt/postgresql@15/bin:/usr/bin:/bin:/usr/sbin:/sbin:${PATH:-}"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"
BACKEND_DIR="${REPO_ROOT}/backend"
ENV_FILE="${BACKEND_DIR}/.env"
DEV_DIR="${REPO_ROOT}/.fitnexus-dev"
LOG_FILE="${DEV_DIR}/backend.log"
PID_FILE="${DEV_DIR}/backend.pid"
LOCK_DIR="${DEV_DIR}/startup.lock"
LOCK_PID_FILE="${LOCK_DIR}/pid"
STARTUP_TIMEOUT="${FITNEXUS_STARTUP_TIMEOUT_SECONDS:-120}"
PG_TIMEOUT="${FITNEXUS_PG_TIMEOUT_SECONDS:-30}"

mkdir -p "${DEV_DIR}"

log() {
    printf '[FITNEXUS] %s\n' "$*"
}

err() {
    printf '[FITNEXUS ERROR] %s\n' "$*" >&2
}

redact_secrets() {
    sed -E \
        -e 's/([Pp][Aa][Ss][Ss][Ww][Oo][Rr][Dd]|PWD|pwd)=([^[:space:],;'\''"]+)/\1=***REDACTED***/g' \
        -e 's#(jdbc:postgresql://[^:/@]+:)[^@]+@#\1***REDACTED***@#g'
}

acquire_lock() {
    local waited=0
    while ! mkdir "${LOCK_DIR}" 2>/dev/null; do
        if [[ -f "${LOCK_PID_FILE}" ]]; then
            local lock_pid
            lock_pid="$(cat "${LOCK_PID_FILE}" 2>/dev/null || true)"
            if [[ -n "${lock_pid}" ]] && ! kill -0 "${lock_pid}" 2>/dev/null; then
                rm -rf "${LOCK_DIR}" 2>/dev/null || true
                continue
            fi
        fi
        if (( waited >= 30 )); then
            err "Timed out waiting for another FITNEXUS startup invocation (${LOCK_DIR})."
            exit 1
        fi
        sleep 1
        waited=$((waited + 1))
    done
    printf '%s\n' "$$" > "${LOCK_PID_FILE}"
}

release_lock() {
    rm -rf "${LOCK_DIR}" 2>/dev/null || true
}
trap release_lock EXIT

load_env_file() {
    if [[ ! -f "${ENV_FILE}" ]]; then
        err "Missing ${ENV_FILE}."
        err "Copy ${BACKEND_DIR}/.env.example to ${ENV_FILE} and configure your local PostgreSQL credentials."
        exit 1
    fi

    while IFS= read -r raw_line || [[ -n "${raw_line}" ]]; do
        # Trim leading and trailing whitespace
        local line="${raw_line#"${raw_line%%[![:space:]]*}"}"
        line="${line%"${line##*[![:space:]]}"}"
        [[ -z "${line}" || "${line}" == \#* ]] && continue
        [[ "${line}" == export[[:space:]]* ]] && line="${line#export}" && line="${line#"${line%%[![:space:]]*}"}"
        [[ "${line}" != *=* ]] && continue

        local key="${line%%=*}"
        local val="${line#*=}"
        key="${key%"${key##*[![:space:]]}"}"
        val="${val#"${val%%[![:space:]]*}"}"

        if [[ ! "${key}" =~ ^[A-Za-z_][A-Za-z0-9_]*$ ]]; then
            continue
        fi

        if [[ "${val}" == \"*\" && "${val}" == *\" && ${#val} -ge 2 ]]; then
            val="${val:1:${#val}-2}"
        elif [[ "${val}" == \'*\' && "${val}" == *\' && ${#val} -ge 2 ]]; then
            val="${val:1:${#val}-2}"
        fi

        # Preserve caller-provided environment overrides (e.g., CI or test overrides)
        if [[ -z "${!key+x}" ]]; then
            export "${key}=${val}"
        fi
    done < "${ENV_FILE}"
}

parse_jdbc_host_port() {
    local url="$1"
    local default_host="${2:-localhost}"
    local default_port="${3:-5432}"
    if [[ "${url}" =~ ^jdbc:postgresql://([^:/?]+)(:([0-9]+))? ]]; then
        local h="${BASH_REMATCH[1]}"
        local p="${BASH_REMATCH[3]:-${default_port}}"
        printf '%s:%s\n' "${h}" "${p}"
    else
        printf '%s:%s\n' "${default_host}" "${default_port}"
    fi
}

is_local_host() {
    local host="$1"
    [[ "${host}" == "localhost" || "${host}" == "127.0.0.1" || "${host}" == "::1" ]]
}

check_postgres_ready() {
    local host="$1"
    local port="$2"
    if command -v pg_isready >/dev/null 2>&1; then
        pg_isready -h "${host}" -p "${port}" >/dev/null 2>&1
        return $?
    elif command -v nc >/dev/null 2>&1; then
        nc -z "${host}" "${port}" >/dev/null 2>&1
        return $?
    fi
    return 1
}

find_homebrew_pg_formula_for_port() {
    local target_port="$1"
    local conf
    for conf in \
        /opt/homebrew/var/postgresql@*/postgresql.conf \
        /opt/homebrew/var/postgres/postgresql.conf \
        /usr/local/var/postgresql@*/postgresql.conf \
        /usr/local/var/postgres/postgresql.conf; do
        [[ -f "${conf}" ]] || continue
        local configured_port=""
        configured_port="$(grep -E '^[[:space:]]*port[[:space:]]*=[[:space:]]*[0-9]+' "${conf}" | tail -n 1 | sed -E 's/.*=[[:space:]]*([0-9]+).*/\1/' || true)"
        if [[ -z "${configured_port}" ]]; then
            configured_port="5432"
        fi
        if [[ "${configured_port}" == "${target_port}" ]]; then
            basename "$(dirname "${conf}")"
            return 0
        fi
    done
    return 1
}

ensure_postgres_running() {
    local host="$1"
    local port="$2"

    if check_postgres_ready "${host}" "${port}"; then
        log "PostgreSQL is ready at ${host}:${port}."
        return 0
    fi

    if ! is_local_host "${host}"; then
        err "PostgreSQL at ${host}:${port} is not reachable, and automatic start only supports local hosts."
        exit 1
    fi

    local formula=""
    if command -v brew >/dev/null 2>&1; then
        formula="$(find_homebrew_pg_formula_for_port "${port}" || true)"
    fi

    if [[ -z "${formula}" ]]; then
        err "PostgreSQL is not accepting connections on ${host}:${port}, and no matching local Homebrew PostgreSQL cluster configuration was found for port ${port}."
        err "Start your local PostgreSQL instance on ${host}:${port} and retry."
        exit 1
    fi

    # Put the matching formula's bin directory first so pg_isready matches
    if [[ -d "/opt/homebrew/opt/${formula}/bin" ]]; then
        export PATH="/opt/homebrew/opt/${formula}/bin:${PATH}"
    elif [[ -d "/usr/local/opt/${formula}/bin" ]]; then
        export PATH="/usr/local/opt/${formula}/bin:${PATH}"
    fi

    log "PostgreSQL on ${host}:${port} is stopped. Starting Homebrew service '${formula}'..."
    if ! brew services start "${formula}" >/dev/null 2>&1; then
        err "Failed to start Homebrew service '${formula}'."
        brew services list >&2 || true
        exit 1
    fi

    local waited=0
    while (( waited < PG_TIMEOUT )); do
        if check_postgres_ready "${host}" "${port}"; then
            log "PostgreSQL (${formula}) is now accepting connections on ${host}:${port}."
            return 0
        fi
        sleep 1
        waited=$((waited + 1))
    done

    err "PostgreSQL (${formula}) did not become ready on ${host}:${port} within ${PG_TIMEOUT}s."
    if [[ -f "/opt/homebrew/var/log/${formula}.log" ]]; then
        err "Check PostgreSQL log: /opt/homebrew/var/log/${formula}.log"
    fi
    exit 1
}

get_listening_pids() {
    local port="$1"
    if command -v lsof >/dev/null 2>&1; then
        lsof -nP -iTCP:"${port}" -sTCP:LISTEN -t 2>/dev/null | sort -u || true
    fi
}

is_fitnexus_pid() {
    local pid="$1"
    local cmd
    cmd="$(ps -p "${pid}" -o command= 2>/dev/null || true)"
    [[ -n "${cmd}" ]] || return 1
    if [[ "${cmd}" == *"com.fitnexus.FitnexusApplication"* || "${cmd}" == *"fitnexus-backend"* || "${cmd}" == *"${BACKEND_DIR}"* ]]; then
        return 0
    fi
    return 1
}

probe_health() {
    local health_url="$1"
    local tmp_body
    tmp_body="$(mktemp)"
    local http_code
    http_code="$(curl -sS -o "${tmp_body}" -w "%{http_code}" --max-time 3 "${health_url}" 2>/dev/null || true)"
    [[ -z "${http_code}" ]] && http_code="000"
    local body
    body="$(cat "${tmp_body}" 2>/dev/null || true)"
    rm -f "${tmp_body}"

    LAST_HEALTH_CODE="${http_code}"
    LAST_HEALTH_BODY="${body}"

    if [[ "${http_code}" == "200" ]] && [[ "${body}" =~ \"status\"[[:space:]]*:[[:space:]]*\"UP\" ]]; then
        return 0
    fi
    return 1
}

resolve_java_for_backend() {
    local candidate=""
    # Prefer Java 21 (matches backend toolchain and Gradle 8.14.3 compatibility)
    if [[ -x "/usr/libexec/java_home" ]]; then
        candidate="$(/usr/libexec/java_home -v 21 2>/dev/null || true)"
    fi
    if [[ -z "${candidate}" && -x "/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home/bin/java" ]]; then
        candidate="/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home"
    fi
    if [[ -z "${candidate}" && -d "${HOME}/.gradle/jdks" ]]; then
        local jdk_java
        jdk_java="$(find "${HOME}/.gradle/jdks" -maxdepth 5 -path "*/Contents/Home/bin/java" -type f 2>/dev/null | grep -E '21' | head -n 1 || true)"
        if [[ -n "${jdk_java}" ]]; then
            candidate="$(dirname "$(dirname "${jdk_java}")")"
        fi
    fi

    if [[ -n "${candidate}" && -x "${candidate}/bin/java" ]]; then
        BACKEND_JAVA_HOME="${candidate}"
        BACKEND_HAS_LOCAL_JAVA21="true"
        return 0
    fi

    # Fallback: ensure JAVA_HOME is set for Gradle wrapper launcher; omit --no-daemon so gradle-daemon-jvm.properties provisions Java 21
    if [[ -z "${JAVA_HOME:-}" && -x "/usr/libexec/java_home" ]]; then
        BACKEND_JAVA_HOME="$(/usr/libexec/java_home 2>/dev/null || true)"
    else
        BACKEND_JAVA_HOME="${JAVA_HOME:-}"
    fi
    BACKEND_HAS_LOCAL_JAVA21="false"
}

find_fitnexus_listener_pid() {
    local port="$1"
    local pid
    for pid in $(get_listening_pids "${port}"); do
        if is_fitnexus_pid "${pid}"; then
            printf '%s\n' "${pid}"
            return 0
        fi
    done
    return 1
}

check_port_ownership_and_reuse() {
    local port="$1"
    local health_url="$2"
    local pids
    pids="$(get_listening_pids "${port}")"
    if [[ -z "${pids}" ]]; then
        return 1
    fi

    local fitnexus_pid=""
    local pid
    for pid in ${pids}; do
        if is_fitnexus_pid "${pid}"; then
            fitnexus_pid="${pid}"
            break
        fi
    done

    if [[ -z "${fitnexus_pid}" ]]; then
        local first_pid first_cmd
        first_pid="$(printf '%s\n' "${pids}" | head -n 1)"
        first_cmd="$(ps -p "${first_pid}" -o command= 2>/dev/null || printf 'unknown')"
        err "Port ${port} is already occupied by a non-FITNEXUS process (PID ${first_pid}: ${first_cmd})."
        err "Stop that process manually or update SERVER_PORT in ${ENV_FILE}."
        exit 1
    fi

    if probe_health "${health_url}"; then
        printf '%s\n' "${fitnexus_pid}" > "${PID_FILE}"
        log "Reusing healthy FITNEXUS backend (PID ${fitnexus_pid}) at ${health_url}."
        exit 0
    fi

    log "FITNEXUS backend (PID ${fitnexus_pid}) is already bound to port ${port}; waiting for ${health_url}..."
    local waited=0
    while (( waited < STARTUP_TIMEOUT )); do
        if probe_health "${health_url}"; then
            printf '%s\n' "${fitnexus_pid}" > "${PID_FILE}"
            log "Existing FITNEXUS backend is now healthy (PID ${fitnexus_pid})."
            exit 0
        fi
        if ! kill -0 "${fitnexus_pid}" 2>/dev/null; then
            err "Existing FITNEXUS backend process (PID ${fitnexus_pid}) exited before becoming healthy."
            err "Inspect backend log: ${LOG_FILE}"
            exit 1
        fi
        sleep 1
        waited=$((waited + 1))
    done

    err "Existing FITNEXUS backend (PID ${fitnexus_pid}) did not become healthy within ${STARTUP_TIMEOUT}s (HTTP ${LAST_HEALTH_CODE:-000})."
    err "Inspect backend log: ${LOG_FILE}"
    exit 1
}

wait_if_saved_pid_booting() {
    local port="$1"
    local health_url="$2"
    [[ -f "${PID_FILE}" ]] || return 1
    local saved_pid
    saved_pid="$(cat "${PID_FILE}" 2>/dev/null || true)"
    [[ -n "${saved_pid}" ]] || return 1
    if kill -0 "${saved_pid}" 2>/dev/null && is_fitnexus_pid "${saved_pid}"; then
        log "FITNEXUS backend startup already in progress (PID ${saved_pid}); waiting for ${health_url}..."
        local waited=0
        while (( waited < STARTUP_TIMEOUT )); do
            if probe_health "${health_url}"; then
                local real_pid
                real_pid="$(find_fitnexus_listener_pid "${port}" || printf '%s' "${saved_pid}")"
                printf '%s\n' "${real_pid}" > "${PID_FILE}"
                log "FITNEXUS backend is healthy (PID ${real_pid})."
                exit 0
            fi
            if ! kill -0 "${saved_pid}" 2>/dev/null; then
                return 1
            fi
            sleep 1
            waited=$((waited + 1))
        done
        err "FITNEXUS backend (PID ${saved_pid}) timed out waiting for ${health_url}."
        exit 1
    fi
    return 1
}

print_log_tail_and_fail() {
    local reason="$1"
    local health_url="$2"
    err "${reason}"
    err "Health check URL: ${health_url} (last HTTP ${LAST_HEALTH_CODE:-000}${LAST_HEALTH_BODY:+, body: ${LAST_HEALTH_BODY}})"
    err "Backend log file: ${LOG_FILE}"
    if [[ -f "${LOG_FILE}" ]]; then
        err "--- Last 30 lines of ${LOG_FILE} (credentials redacted) ---"
        tail -n 30 "${LOG_FILE}" | redact_secrets >&2 || true
        err "---------------------------------------------------------"
    fi
    exit 1
}

cleanup_spawned_fitnexus() {
    local launcher_pid="$1"
    local port="$2"
    if [[ -n "${launcher_pid}" ]] && kill -0 "${launcher_pid}" 2>/dev/null; then
        # Terminate direct FITNEXUS children of launcher if any
        if command -v pkill >/dev/null 2>&1; then
            pkill -TERM -P "${launcher_pid}" 2>/dev/null || true
        fi
        kill -TERM "${launcher_pid}" 2>/dev/null || true
    fi
    local listener_pid
    listener_pid="$(find_fitnexus_listener_pid "${port}" || true)"
    if [[ -n "${listener_pid}" ]] && is_fitnexus_pid "${listener_pid}"; then
        kill -TERM "${listener_pid}" 2>/dev/null || true
    fi
}

main() {
    acquire_lock
    load_env_file

    local backend_port="${SERVER_PORT:-8080}"
    local health_url="http://127.0.0.1:${backend_port}/actuator/health"

    local tx_endpoint rpt_endpoint
    tx_endpoint="$(parse_jdbc_host_port "${FITNEXUS_TX_DB_URL:-jdbc:postgresql://localhost:5432/fitnexus_transactional}" "localhost" "5432")"
    rpt_endpoint="$(parse_jdbc_host_port "${FITNEXUS_RPT_DB_URL:-jdbc:postgresql://localhost:5432/fitnexus_reporting}" "localhost" "5432")"

    local tx_host="${tx_endpoint%%:*}"
    local tx_port="${tx_endpoint##*:}"
    local rpt_host="${rpt_endpoint%%:*}"
    local rpt_port="${rpt_endpoint##*:}"

    ensure_postgres_running "${tx_host}" "${tx_port}"
    if [[ "${rpt_endpoint}" != "${tx_endpoint}" ]]; then
        ensure_postgres_running "${rpt_host}" "${rpt_port}"
    fi

    # Reuse if FITNEXUS backend is already running or booting
    check_port_ownership_and_reuse "${backend_port}" "${health_url}" || true
    wait_if_saved_pid_booting "${backend_port}" "${health_url}" || true

    if [[ ! -x "${BACKEND_DIR}/gradlew" ]]; then
        err "Backend Gradle wrapper not found or not executable: ${BACKEND_DIR}/gradlew"
        exit 1
    fi

    resolve_java_for_backend

    local gradle_args=("--console=plain" "bootRun")
    if [[ "${BACKEND_HAS_LOCAL_JAVA21}" == "true" ]]; then
        gradle_args=("--no-daemon" "--console=plain" "bootRun")
    fi

    : > "${LOG_FILE}"
    {
        printf '=== FITNEXUS Local Backend Start (%s) ===\n' "$(date '+%Y-%m-%d %H:%M:%S %Z')"
        printf 'Backend Dir: %s\n' "${BACKEND_DIR}"
        printf 'Port: %s | Profile: %s | DB Endpoints: %s, %s\n' \
            "${backend_port}" "${SPRING_PROFILES_ACTIVE:-local}" "${tx_endpoint}" "${rpt_endpoint}"
        printf '==========================================\n'
    } >> "${LOG_FILE}"

    log "Starting FITNEXUS Spring Boot backend on port ${backend_port} (log: ${LOG_FILE})..."

    (
        cd "${BACKEND_DIR}"
        if [[ -n "${BACKEND_JAVA_HOME:-}" ]]; then
            export JAVA_HOME="${BACKEND_JAVA_HOME}"
            export PATH="${JAVA_HOME}/bin:${PATH}"
        fi
        # Fully detach stdio and close inherited FDs (e.g., Gradle ExecOperations pipes)
        exec </dev/null >>"${LOG_FILE}" 2>&1
        for fd in 3 4 5 6 7 8 9; do
            eval "exec ${fd}>&-" 2>/dev/null || true
        done
        exec nohup "${BACKEND_DIR}/gradlew" -p "${BACKEND_DIR}" "${gradle_args[@]}"
    ) &
    local launcher_pid=$!
    printf '%s\n' "${launcher_pid}" > "${PID_FILE}"

    LAST_HEALTH_CODE="000"
    LAST_HEALTH_BODY=""

    local waited=0
    while (( waited < STARTUP_TIMEOUT )); do
        if probe_health "${health_url}"; then
            local listener_pid
            listener_pid="$(find_fitnexus_listener_pid "${backend_port}" || true)"
            if [[ -n "${listener_pid}" ]]; then
                printf '%s\n' "${listener_pid}" > "${PID_FILE}"
            else
                # Ensure port is actually owned by FITNEXUS if bound by another process
                local other_pids
                other_pids="$(get_listening_pids "${backend_port}")"
                if [[ -n "${other_pids}" ]]; then
                    err "Health endpoint responded, but port ${backend_port} is not owned by FITNEXUS (PIDs: ${other_pids})."
                    exit 1
                fi
            fi
            log "FITNEXUS backend is UP (PID ${listener_pid:-${launcher_pid}}). Health: ${health_url} | Emulator URL: http://10.0.2.2:${backend_port}/"
            exit 0
        fi

        # Abort immediately if a non-FITNEXUS process bound the port mid-startup
        local current_pids
        current_pids="$(get_listening_pids "${backend_port}")"
        if [[ -n "${current_pids}" ]]; then
            local found_fitnexus="false"
            local p
            for p in ${current_pids}; do
                if is_fitnexus_pid "${p}"; then
                    found_fitnexus="true"
                    break
                fi
            done
            if [[ "${found_fitnexus}" == "false" ]]; then
                cleanup_spawned_fitnexus "${launcher_pid}" "${backend_port}"
                err "Port ${backend_port} was claimed by an unrelated process (PIDs: ${current_pids}) during startup."
                exit 1
            fi
        fi

        # Fail fast if launcher exited before backend became healthy
        if ! kill -0 "${launcher_pid}" 2>/dev/null; then
            local orphan_fitnexus_pid
            orphan_fitnexus_pid="$(find_fitnexus_listener_pid "${backend_port}" || true)"
            if [[ -z "${orphan_fitnexus_pid}" ]]; then
                rm -f "${PID_FILE}" 2>/dev/null || true
                print_log_tail_and_fail "FITNEXUS backend exited before passing health check." "${health_url}"
            fi
        fi

        sleep 1
        waited=$((waited + 1))
    done

    cleanup_spawned_fitnexus "${launcher_pid}" "${backend_port}"
    rm -f "${PID_FILE}" 2>/dev/null || true
    print_log_tail_and_fail "Timed out after ${STARTUP_TIMEOUT}s waiting for FITNEXUS backend health check." "${health_url}"
}

main "$@"
