#!/usr/bin/env bash
# Humite 本地一键启动入口：./dev.sh [up|rebuild|stop|restart|status|logs [api|worker|web|build]]
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
RUN_DIR="$REPO_ROOT/.local/run"
LOG_DIR="$REPO_ROOT/.local/logs"
CMD="${1:-up}"

show_status() {
  for svc in api worker web; do
    local pid_file="$RUN_DIR/$svc.pid"
    if [[ -f "$pid_file" ]]; then
      local pid
      pid="$(tr -dc '0-9' < "$pid_file")"
      if [[ -n "$pid" ]] && kill -0 "$pid" 2>/dev/null; then
        echo "  $svc: 运行中 (PID $pid)"
      else
        echo "  $svc: 已停止（残留 PID $pid）"
      fi
    else
      echo "  $svc: 已停止"
    fi
  done
  local api_port="${HUMITE_API_PORT:-8080}"
  local web_port="${HUMITE_WEB_PORT:-4173}"
  [[ -f "$REPO_ROOT/.local/api-port" ]] && api_port="$(tr -dc '0-9' < "$REPO_ROOT/.local/api-port")"
  echo "  前端 Web : http://127.0.0.1:${web_port}"
  echo "  后端 API : http://127.0.0.1:${api_port}/actuator/health"
}

case "$CMD" in
  up|start)
    shift || true
    exec bash "$REPO_ROOT/scripts/start-local.sh" --with-web --detach "$@"
    ;;
  rebuild|--build)
    exec bash "$REPO_ROOT/scripts/start-local.sh" --with-web --detach --build
    ;;
  stop|down)
    exec bash "$REPO_ROOT/scripts/stop-local.sh"
    ;;
  restart)
    bash "$REPO_ROOT/scripts/stop-local.sh" >/dev/null
    exec bash "$REPO_ROOT/scripts/start-local.sh" --with-web --detach
    ;;
  status)
    echo "Humite 运行状态："
    show_status
    ;;
  logs)
    svc="${2:-api}"
    log_file="$LOG_DIR/$svc.log"
    [[ -f "$log_file" ]] || { echo "未找到日志文件: $log_file" >&2; exit 1; }
    exec tail -n 80 -f "$log_file"
    ;;
  *)
    echo "用法: ./dev.sh [up|rebuild|stop|restart|status|logs [api|worker|web|build]]" >&2
    exit 1
    ;;
esac
