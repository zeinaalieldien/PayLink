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
GIT_SHA="$(git rev-parse --short HEAD 2>/dev/null || date +%Y%m%d%H%M%S)"
TARGET_TAG="${1:-${IMAGE_TAG:-$GIT_SHA}}"

mkdir -p .deploy
if [[ -f ".deploy/current-version" ]]; then
  PREVIOUS_TAG="$(cat .deploy/current-version | tr -d '[:space:]')"
  if [[ -n "$PREVIOUS_TAG" && "$PREVIOUS_TAG" != "$TARGET_TAG" ]]; then
    echo "$PREVIOUS_TAG" > .deploy/previous-version
  fi
fi

echo "Building image ${APP_IMAGE}:${TARGET_TAG}..."
IMAGE_TAG="$TARGET_TAG" docker compose build app
docker tag "${APP_IMAGE}:${TARGET_TAG}" "${APP_IMAGE}:latest"

echo "Starting MySQL, RabbitMQ, and PayLink app (IMAGE_TAG=${TARGET_TAG})..."
IMAGE_TAG="$TARGET_TAG" docker compose up -d mysql rabbitmq
IMAGE_TAG="$TARGET_TAG" docker compose up -d --no-build app

echo "Running post-deployment health verification..."
if "${SCRIPT_DIR}/health-check.sh"; then
  echo "$TARGET_TAG" > .deploy/current-version
  echo "Deployment succeeded. Active version: ${APP_IMAGE}:${TARGET_TAG}"
else
  echo "ERROR: Deployment verification failed for ${APP_IMAGE}:${TARGET_TAG}."
  echo "Persistent volumes were preserved. To roll back run: ./scripts/rollback-local.sh"
  exit 1
fi
