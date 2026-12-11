#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8081}"
VUS="${VUS:-25}"
DURATION="${DURATION:-2m}"
OUT_DIR="${OUT_DIR:-benchmarks}"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "${SCRIPT_DIR}/../.." && pwd)"
mkdir -p "${ROOT_DIR}/${OUT_DIR}"

SUMMARY_JSON="${ROOT_DIR}/${OUT_DIR}/step0-k6-summary.json"

if command -v k6 >/dev/null 2>&1; then
    echo "Running k6 locally (VUS=${VUS}, DURATION=${DURATION}, BASE_URL=${BASE_URL})..."
    k6 run \
        -e BASE_URL="${BASE_URL}" \
        -e VUS="${VUS}" \
        -e DURATION="${DURATION}" \
        --summary-export="${SUMMARY_JSON}" \
        "${SCRIPT_DIR}/baseline.js"
else
    echo "Running k6 via Docker grafana/k6 (VUS=${VUS}, DURATION=${DURATION}, BASE_URL=${BASE_URL})..."
    docker run --rm -i \
        --network host \
        -v "${ROOT_DIR}:/workspace" \
        -w /workspace \
        grafana/k6 run \
        -e BASE_URL="${BASE_URL}" \
        -e VUS="${VUS}" \
        -e DURATION="${DURATION}" \
        --summary-export="/workspace/${OUT_DIR}/step0-k6-summary.json" \
        "/workspace/scripts/k6/baseline.js"
fi

echo "Saved summary to ${SUMMARY_JSON}"
