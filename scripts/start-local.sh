#!/usr/bin/env bash
# Humite 本地启动脚本：静默执行并将日志写入 .local/logs/，终端仅显示每一步在做什么与最终访问地址。
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
SERVER_DIR="$REPO_ROOT/apps/server"
WEB_DIR="$REPO_ROOT/apps/web"
RUN_DIR="$REPO_ROOT/.local/run"
LOG_DIR="$REPO_ROOT/.local/logs"

BUILD_MODE="auto"   # auto | force | skip
WITH_WEB=false
DETACH=false

for arg in "$@"; do
  case "$arg" in
    --build) BUILD_MODE="force" ;;
    --skip-build) BUILD_MODE="skip" ;;
    --with-web) WITH_WEB=true ;;
    --detach|-d) DETACH=true ;;
    --help|-h)
      echo "用法: scripts/start-local.sh [--with-web] [--detach] [--build|--skip-build]"
      exit 0
      ;;
    *)
      echo "未知参数: $arg" >&2
      exit 1
      ;;
  esac
done

TOTAL_STEPS=4
[[ "$WITH_WEB" == true ]] && TOTAL_STEPS=5
step() { printf "[%d/%d] %s\n" "$1" "$TOTAL_STEPS" "$2"; }

# ── Step 1: 环境与密钥准备 ───────────────────────────────────────────────────
step 1 "准备运行环境、本地数据库与加密密钥..."

if [[ -z "${JAVA_HOME:-}" ]] || [[ ! -x "$JAVA_HOME/bin/java" ]]; then
  for candidate in \
    /opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home \
    /opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home \
    /Library/Java/JavaVirtualMachines/*.jdk/Contents/Home; do
    if [[ -x "$candidate/bin/java" ]]; then
      export JAVA_HOME="$candidate"
      export PATH="$JAVA_HOME/bin:$PATH"
      break
    fi
  done
fi
JAVA_BIN="${JAVA_HOME:+$JAVA_HOME/bin/}java"
if ! command -v "$JAVA_BIN" >/dev/null 2>&1; then
  echo "  ✖ 未找到 JDK 21+，请先安装或设置 JAVA_HOME。" >&2
  exit 1
fi
export PATH="/opt/homebrew/bin:/usr/local/bin:$PATH"

API_PORT="${HUMITE_API_PORT:-8080}"
WEB_PORT="${HUMITE_WEB_PORT:-4173}"
if [[ ! "$API_PORT" =~ ^[0-9]+$ || ! "$WEB_PORT" =~ ^[0-9]+$ ]]; then
  echo "  ✖ HUMITE_API_PORT / HUMITE_WEB_PORT 必须是数字端口。" >&2
  exit 1
fi
export HUMITE_API_PORT="$API_PORT"
export HUMITE_WEB_PORT="$WEB_PORT"
API_HEALTH_URL="http://127.0.0.1:${API_PORT}/actuator/health"
WEB_URL="http://127.0.0.1:${WEB_PORT}"

LOCAL_LIBRARY_ROOT="${HUMITE_LIBRARY_MAIN:-$REPO_ROOT/.local/library}"
[[ "$LOCAL_LIBRARY_ROOT" != /* ]] && LOCAL_LIBRARY_ROOT="$REPO_ROOT/${LOCAL_LIBRARY_ROOT#./}"
export HUMITE_STORAGE_ROOTS_0_NAME="${HUMITE_STORAGE_ROOTS_0_NAME:-主书库}"
export HUMITE_STORAGE_ROOTS_0_PATH="${HUMITE_STORAGE_ROOTS_0_PATH:-$LOCAL_LIBRARY_ROOT}"
export HUMITE_FONT_STORAGE_PATH="${HUMITE_FONT_STORAGE_PATH:-$LOCAL_LIBRARY_ROOT/.humite-assets/fonts}"
export HUMITE_CONTENT_STORAGE_PATH="${HUMITE_CONTENT_STORAGE_PATH:-$HOME/.humite/content}"

mkdir -p "$RUN_DIR" "$LOG_DIR" "$LOCAL_LIBRARY_ROOT" "$HUMITE_FONT_STORAGE_PATH"

ensure_key() {
  local env_name="$1"
  local key_file="$2"
  if [[ -z "${!env_name:-}" ]]; then
    umask 077
    if [[ ! -s "$key_file" ]]; then
      mkdir -p "$(dirname "$key_file")"
      if command -v openssl >/dev/null 2>&1; then
        openssl rand -hex 32 > "$key_file"
      else
        python3 - "$key_file" <<'PY'
import secrets, sys
with open(sys.argv[1], "w", encoding="ascii") as f:
    f.write(secrets.token_hex(32))
PY
      fi
    fi
    export "$env_name=$(tr -d '\n' < "$key_file")"
  fi
}

ensure_key HUMITE_AI_SETTINGS_ENCRYPTION_KEY "${HUMITE_LOCAL_AI_SETTINGS_KEY_FILE:-$REPO_ROOT/.local/ai-settings-encryption-key}"
ensure_key HUMITE_TWO_FACTOR_ENCRYPTION_KEY "${HUMITE_LOCAL_TWO_FACTOR_KEY_FILE:-$REPO_ROOT/.local/two-factor-encryption-key}"

if [[ -z "${HUMITE_DATABASE_URL:-}" ]] && command -v psql >/dev/null 2>&1; then
  LOCAL_DB_USER="${HUMITE_DATABASE_USER:-humite}"
  LOCAL_DB_PASS="${HUMITE_DATABASE_PASSWORD:-humite-local-dev}"
  if [[ ! "$LOCAL_DB_USER" =~ ^[A-Za-z_][A-Za-z0-9_]*$ || ! "$LOCAL_DB_PASS" =~ ^[A-Za-z0-9._@%+=-]+$ ]]; then
    echo "  ✖ 数据库用户名/密码包含不支持的字符，请改为设置 HUMITE_DATABASE_URL。" >&2
    exit 1
  fi
  if ! PGPASSWORD="$LOCAL_DB_PASS" psql -h localhost -U "$LOCAL_DB_USER" -d humite -c "SELECT 1" >/dev/null 2>&1; then
    psql -h localhost -d postgres -v ON_ERROR_STOP=1 <<SQL >/dev/null 2>&1 || true
DO \$\$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '$LOCAL_DB_USER') THEN
    EXECUTE format('CREATE ROLE %I LOGIN PASSWORD %L', '$LOCAL_DB_USER', '$LOCAL_DB_PASS');
  END IF;
END
\$\$;
SELECT format('CREATE DATABASE humite OWNER %I', '$LOCAL_DB_USER')
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'humite')\\gexec
SQL
  fi
fi

port_in_use() {
  python3 - "$1" <<'PY'
import socket, sys
try:
    with socket.create_connection(("127.0.0.1", int(sys.argv[1])), timeout=0.4):
        sys.exit(0)
except OSError:
    sys.exit(1)
PY
}

# ── Step 2: 清理旧进程 ───────────────────────────────────────────────────────
step 2 "清理旧的受管进程与过期快照..."
bash "$SCRIPT_DIR/stop-local.sh" >/dev/null

# ── Step 3: 检查 / 打包后端 JAR ──────────────────────────────────────────────
find_target_jar() {
  ls -t "$SERVER_DIR/target"/humite-*.jar 2>/dev/null | grep -vE -- '-(sources|javadoc)\.jar$' | head -n 1 || true
}
SOURCE_JAR="$(find_target_jar)"
NEED_BUILD=false
if [[ "$BUILD_MODE" == "force" ]]; then
  NEED_BUILD=true
elif [[ "$BUILD_MODE" == "skip" ]]; then
  if [[ -z "$SOURCE_JAR" || ! -s "$SOURCE_JAR" ]]; then
    echo "  ✖ 未找到已打包的后端 JAR，请先运行 ./dev.sh rebuild。" >&2
    exit 1
  fi
else
  if [[ -z "$SOURCE_JAR" || ! -s "$SOURCE_JAR" ]]; then
    NEED_BUILD=true
  elif find "$SERVER_DIR/src" "$SERVER_DIR/pom.xml" -type f -newer "$SOURCE_JAR" -print -quit 2>/dev/null | grep -q .; then
    NEED_BUILD=true
  fi
fi

if [[ "$NEED_BUILD" == true ]]; then
  step 3 "打包后端服务 JAR（日志写入 .local/logs/build.log）..."
  rm -f "$SERVER_DIR/target"/humite-*.jar
  if ! "$SERVER_DIR/mvnw" -f "$SERVER_DIR/pom.xml" -DskipTests package > "$LOG_DIR/build.log" 2>&1; then
    echo "  ✖ 后端打包失败，最近错误：" >&2
    tail -n 25 "$LOG_DIR/build.log" >&2
    exit 1
  fi
  SOURCE_JAR="$(find_target_jar)"
else
  step 3 "后端源码无变更，复用现有 JAR（跳过打包）..."
fi

if [[ -z "$SOURCE_JAR" || ! -s "$SOURCE_JAR" ]]; then
  echo "  ✖ 未找到后端 JAR：$SERVER_DIR/target" >&2
  exit 1
fi

RUNTIME_JAR="$RUN_DIR/humite-$(date +%Y%m%d-%H%M%S)-$$.jar"
cp "$SOURCE_JAR" "$RUNTIME_JAR"
chmod 0444 "$RUNTIME_JAR"

old_jars="$(ls -t "$RUN_DIR"/humite-*.jar 2>/dev/null | tail -n +4 || true)"
if [[ -n "$old_jars" ]]; then
  while IFS= read -r jar_path; do
    chmod u+w "$jar_path" 2>/dev/null || true
    rm -f "$jar_path"
  done <<< "$old_jars"
fi

# ── Step 4: 启动后端 API + Worker ───────────────────────────────────────────
step 4 "启动后端 API (:${API_PORT}) 与 Worker 后台任务..."
if port_in_use "$API_PORT"; then
  echo "  ✖ 端口 $API_PORT 已被其他进程占用。" >&2
  exit 1
fi

nohup "$JAVA_BIN" -jar "$RUNTIME_JAR" --spring.profiles.active=api > "$LOG_DIR/api.log" 2>&1 < /dev/null &
API_PID=$!
echo "$API_PID" > "$RUN_DIR/api.pid"

nohup "$JAVA_BIN" -jar "$RUNTIME_JAR" --spring.profiles.active=worker > "$LOG_DIR/worker.log" 2>&1 < /dev/null &
WORKER_PID=$!
echo "$WORKER_PID" > "$RUN_DIR/worker.pid"

API_READY=false
for _ in {1..240}; do
  if ! kill -0 "$API_PID" 2>/dev/null || ! kill -0 "$WORKER_PID" 2>/dev/null; then
    break
  fi
  if curl --silent --fail --max-time 1 "$API_HEALTH_URL" >/dev/null; then
    API_READY=true
    break
  fi
  sleep 0.5
done

if [[ "$API_READY" != true ]]; then
  bash "$SCRIPT_DIR/stop-local.sh" >/dev/null 2>&1 || true
  echo "  ✖ 后端启动失败，最近日志：" >&2
  tail -n 20 "$LOG_DIR/api.log" >&2 || true
  exit 1
fi
echo "$API_PORT" > "$REPO_ROOT/.local/api-port"

# ── Step 5: 启动前端 Web（可选） ────────────────────────────────────────────
WEB_PID=""
if [[ "$WITH_WEB" == true ]]; then
  step 5 "启动前端 Web 开发服务器 (:${WEB_PORT})..."
  if port_in_use "$WEB_PORT"; then
    echo "  ✖ 端口 $WEB_PORT 已被占用，可通过 HUMITE_WEB_PORT 指定其他端口。" >&2
    bash "$SCRIPT_DIR/stop-local.sh" >/dev/null 2>&1 || true
    exit 1
  fi
  VITE_BIN="$WEB_DIR/node_modules/.bin/vite"
  if [[ ! -x "$VITE_BIN" ]]; then
    echo "  ✖ 未找到 Vite，请先执行 pnpm install。" >&2
    bash "$SCRIPT_DIR/stop-local.sh" >/dev/null 2>&1 || true
    exit 1
  fi
  (
    cd "$WEB_DIR"
    HUMITE_API_PORT="$API_PORT" HUMITE_WEB_PORT="$WEB_PORT" \
      nohup "$VITE_BIN" --port "$WEB_PORT" --strictPort > "$LOG_DIR/web.log" 2>&1 < /dev/null &
    echo $! > "$RUN_DIR/web.pid"
  )
  WEB_PID="$(tr -dc '0-9' < "$RUN_DIR/web.pid")"
  WEB_READY=false
  for _ in {1..60}; do
    if ! kill -0 "$WEB_PID" 2>/dev/null; then
      break
    fi
    if port_in_use "$WEB_PORT"; then
      WEB_READY=true
      break
    fi
    sleep 0.25
  done
  if [[ "$WEB_READY" != true ]]; then
    echo "  ✖ 前端启动失败，最近日志：" >&2
    tail -n 20 "$LOG_DIR/web.log" >&2 || true
    bash "$SCRIPT_DIR/stop-local.sh" >/dev/null 2>&1 || true
    exit 1
  fi
fi

echo ""
echo "✅ Humite 启动完成"
[[ "$WITH_WEB" == true ]] && echo "   前端 Web : $WEB_URL (PID $WEB_PID)"
echo "   后端 API : $API_HEALTH_URL (PID $API_PID)"
echo "   后台任务 : Worker 运行中 (PID $WORKER_PID)"
echo "   查看日志 : ./dev.sh logs [api|worker|web|build]"
echo "   停止服务 : ./dev.sh stop"

if [[ "$DETACH" == true ]]; then
  exit 0
fi

cleanup() {
  trap - EXIT INT TERM
  bash "$SCRIPT_DIR/stop-local.sh" >/dev/null 2>&1 || true
}
trap cleanup EXIT INT TERM

if [[ -n "$WEB_PID" ]]; then
  wait "$API_PID" "$WORKER_PID" "$WEB_PID"
else
  wait "$API_PID" "$WORKER_PID"
fi
