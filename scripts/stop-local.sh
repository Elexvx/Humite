#!/usr/bin/env bash
# 根据 PID 与命令行身份停止本仓库快照启动的 Web/API/Worker，避免终止被复用 PID 指向的其他进程。
# Stops Web/API/Worker processes owned by this repository, verifying command identity to avoid terminating reused PIDs.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
RUN_DIR="$REPO_ROOT/.local/run"

stop_profile() {
  local profile="$1"
  local match_token="$2"
  local pid_file="$RUN_DIR/$profile.pid"
  if [[ ! -f "$pid_file" ]]; then
    return 0
  fi

  local pid
  pid="$(tr -dc '0-9' < "$pid_file")"
  if [[ -n "$pid" ]] && kill -0 "$pid" 2>/dev/null; then
    local command
    command="$(ps -p "$pid" -o command= 2>/dev/null || true)"
    if [[ "$command" != *"$match_token"* ]]; then
      echo "Refusing to stop PID $pid because it is not a managed $profile process." >&2
      exit 1
    fi
    kill "$pid" 2>/dev/null || true
    for _ in {1..50}; do
      if ! kill -0 "$pid" 2>/dev/null; then
        break
      fi
      sleep 0.1
    done
    if kill -0 "$pid" 2>/dev/null; then
      kill -9 "$pid" 2>/dev/null || true
    fi
  fi
  rm -f "$pid_file"
}

stop_profile web "vite"
stop_profile api "--spring.profiles.active=api"
stop_profile worker "--spring.profiles.active=worker"
echo "Humite local services stopped."
