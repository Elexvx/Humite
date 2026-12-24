#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
FNOS_DIR="${ROOT_DIR}/fnos"
OUT_DIR="${FPK_OUT_DIR:-${ROOT_DIR}/dist-fpk}"
FNPACK_VERSION="${FNPACK_VERSION:-1.3.4}"

if [[ ! -f "${FNOS_DIR}/manifest" ]]; then
  echo "Missing ${FNOS_DIR}/manifest" >&2
  exit 1
fi

APPNAME="$(awk -F'=' '/^[[:space:]]*appname[[:space:]]*=/ { sub(/\r$/, "", $2); gsub(/^[[:space:]]+|[[:space:]]+$/, "", $2); print $2; exit }' "${FNOS_DIR}/manifest")"
if [[ -z "${APPNAME}" ]]; then
  echo "Could not determine appname from fnos/manifest" >&2
  exit 1
fi

VERSION="${1:-}"
if [[ -z "${VERSION}" ]]; then
  VERSION="$(awk -F'=' '/^[[:space:]]*version[[:space:]]*=/ { sub(/\r$/, "", $2); gsub(/^[[:space:]]+|[[:space:]]+$/, "", $2); print $2; exit }' "${FNOS_DIR}/manifest")"
fi
VERSION="${VERSION#v}"
VERSION="${VERSION#V}"
if [[ -z "${VERSION}" ]]; then
  echo "Could not determine version from fnos/manifest or argument" >&2
  exit 1
fi

resolve_fnpack() {
  if [[ -n "${FNPACK_BIN:-}" && -x "${FNPACK_BIN}" ]]; then
    echo "${FNPACK_BIN}"
    return 0
  fi
  if command -v fnpack >/dev/null 2>&1; then
    command -v fnpack
    return 0
  fi

  local os arch platform bin_dir bin_path url
  os="$(uname -s | tr '[:upper:]' '[:lower:]')"
  arch="$(uname -m)"
  case "${os}:${arch}" in
    linux:x86_64|linux:amd64) platform="linux-amd64" ;;
    linux:aarch64|linux:arm64) platform="linux-arm" ;;
    darwin:arm64|darwin:aarch64) platform="darwin-arm64" ;;
    darwin:x86_64|darwin:amd64) platform="darwin-amd64" ;;
    *)
      echo "Unsupported platform for fnpack download: ${os}/${arch}" >&2
      exit 1
      ;;
  esac

  bin_dir="${ROOT_DIR}/.local/bin"
  bin_path="${bin_dir}/fnpack-${FNPACK_VERSION}"
  if [[ ! -x "${bin_path}" ]]; then
    mkdir -p "${bin_dir}"
    url="https://static2.fnnas.com/fnpack/fnpack-${FNPACK_VERSION}-${platform}"
    echo "Downloading fnpack ${FNPACK_VERSION} (${platform})..." >&2
    curl -fsSL -o "${bin_path}.tmp" "${url}"
    chmod +x "${bin_path}.tmp"
    mv "${bin_path}.tmp" "${bin_path}"
  fi
  echo "${bin_path}"
}

FNPACK_EXEC="$(resolve_fnpack)"

STAGE_DIR="$(mktemp -d)"
cleanup() {
  rm -rf "${STAGE_DIR}"
}
trap cleanup EXIT

cp -R "${FNOS_DIR}" "${STAGE_DIR}/fnos"
find "${STAGE_DIR}/fnos" \( -name '.DS_Store' -o -name '._*' \) -delete
find "${STAGE_DIR}/fnos/cmd" -type f -exec chmod 0755 {} +

# Sync manifest version to requested version if overridden
awk -v ver="${VERSION}" '
  { sub(/\r$/, "") }
  /^[[:space:]]*version[[:space:]]*=/ { print "version=" ver; next }
  { print }
' "${STAGE_DIR}/fnos/manifest" > "${STAGE_DIR}/fnos/manifest.tmp"
mv "${STAGE_DIR}/fnos/manifest.tmp" "${STAGE_DIR}/fnos/manifest"

BUILD_ARGS=(-d "${STAGE_DIR}/fnos")
EXPECT_SIGNED=true

if [[ -n "${FNOS_KEY_CONTENT:-}" || -n "${FNOS_CERT_CONTENT:-}" ]]; then
  if [[ -z "${FNOS_KEY_CONTENT:-}" || -z "${FNOS_CERT_CONTENT:-}" ]]; then
    echo "Both FNOS_KEY_CONTENT and FNOS_CERT_CONTENT must be set together" >&2
    exit 1
  fi
  printf '%s\n' "${FNOS_KEY_CONTENT}" > "${STAGE_DIR}/developer.key"
  printf '%s\n' "${FNOS_CERT_CONTENT}" > "${STAGE_DIR}/developer.crt"
  chmod 600 "${STAGE_DIR}/developer.key" "${STAGE_DIR}/developer.crt"
  BUILD_ARGS+=(--key "${STAGE_DIR}/developer.key" --cert "${STAGE_DIR}/developer.crt")
elif [[ -n "${FNOS_KEY_FILE:-}" || -n "${FNOS_CERT_FILE:-}" ]]; then
  if [[ -z "${FNOS_KEY_FILE:-}" || -z "${FNOS_CERT_FILE:-}" || ! -f "${FNOS_KEY_FILE}" || ! -f "${FNOS_CERT_FILE}" ]]; then
    echo "Both FNOS_KEY_FILE and FNOS_CERT_FILE must point to existing files" >&2
    exit 1
  fi
  BUILD_ARGS+=(--key "${FNOS_KEY_FILE}" --cert "${FNOS_CERT_FILE}")
elif CERT_STATUS="$("${FNPACK_EXEC}" cert status 2>&1 || true)" && printf '%s\n' "${CERT_STATUS}" | grep -qi 'certificate is ready'; then
  : # Use locally imported fnpack developer certificate
else
  if [[ "${FNOS_REQUIRE_SIGN:-0}" == "1" ]]; then
    echo "FNOS_REQUIRE_SIGN=1 is set, but no valid fnOS developer certificate/key is configured" >&2
    exit 1
  fi
  EXPECT_SIGNED=false
  BUILD_ARGS+=(--nosign)
fi

mkdir -p "${OUT_DIR}"
rm -f "${OUT_DIR}/${APPNAME}.fpk" "${OUT_DIR}/humite.fpk" "${OUT_DIR}/humite-v${VERSION}.fpk"

(
  cd "${OUT_DIR}"
  "${FNPACK_EXEC}" build "${BUILD_ARGS[@]}"
)

PRODUCED_FPK="${OUT_DIR}/${APPNAME}.fpk"
if [[ ! -f "${PRODUCED_FPK}" ]]; then
  echo "fnpack did not produce ${APPNAME}.fpk" >&2
  exit 1
fi

if [[ "${EXPECT_SIGNED}" == "true" ]]; then
  for meta_file in META-INF/checksums.json META-INF/developer.crt META-INF/signature.json; do
    if [[ -z "$(tar -zxOf "${PRODUCED_FPK}" "${meta_file}" 2>/dev/null || true)" ]]; then
      echo "Expected signed FPK, but ${meta_file} is missing or empty in ${PRODUCED_FPK}" >&2
      exit 1
    fi
  done
  SIG_JSON="$(tar -zxOf "${PRODUCED_FPK}" META-INF/signature.json 2>/dev/null || true)"
  if ! [[ "${SIG_JSON}" =~ \"signature\"[[:space:]]*:[[:space:]]*\"[^\"]+\" ]]; then
    echo "Expected signed FPK, but META-INF/signature.json has no valid signature field in ${PRODUCED_FPK}" >&2
    exit 1
  fi
fi

TARGET_FPK="${OUT_DIR}/humite-v${VERSION}.fpk"
mv "${PRODUCED_FPK}" "${TARGET_FPK}"
echo "Built fnOS package: ${TARGET_FPK}"
