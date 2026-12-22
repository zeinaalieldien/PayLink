#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
cd "$REPO_ROOT"

if [[ -f ".env" ]]; then
  set -a
  # shellcheck disable=SC1091
  source ".env"
  set +a
fi

APP_IMAGE="${APP_IMAGE:-paylink-app}"
TARGET_TAG="${1:-}"
if [[ -z "$TARGET_TAG" ]]; then
  if [[ -f ".deploy/previous-version" ]]; then
    TARGET_TAG="$(cat .deploy/previous-version | tr -d '[:space:]')"
  fi
fi

if [[ -z "$TARGET_TAG" ]]; then
  echo "ERROR: No target rollback tag supplied and .deploy/previous-version is empty."
  echo "Usage: ./scripts/rollback-local.sh <previous-image-tag>"
  exit 1
fi

if ! docker image inspect "${APP_IMAGE}:${TARGET_TAG}" >/dev/null 2>&1; then
  echo "ERROR: Image '${APP_IMAGE}:${TARGET_TAG}' does not exist locally."
  exit 1
fi

echo "Stopping current app container only (preserving mysql_data and rabbitmq_data volumes)..."
docker compose stop app || true
docker compose rm -f app || true

echo "Restoring ${APP_IMAGE}:${TARGET_TAG}..."
IMAGE_TAG="$TARGET_TAG" docker compose up -d --no-build --no-deps app
docker tag "${APP_IMAGE}:${TARGET_TAG}" "${APP_IMAGE}:latest"

echo "Verifying restored version health..."
"${SCRIPT_DIR}/health-check.sh"

mkdir -p .deploy
if [[ -f ".deploy/current-version" ]]; then
  PREV="$(cat .deploy/current-version | tr -d '[:space:]')"
  if [[ -n "$PREV" && "$PREV" != "$TARGET_TAG" ]]; then
    echo "$PREV" > .deploy/rolled-back-from
  fi
fi
echo "$TARGET_TAG" > .deploy/current-version
echo "Rollback complete. Active version: ${APP_IMAGE}:${TARGET_TAG}"
