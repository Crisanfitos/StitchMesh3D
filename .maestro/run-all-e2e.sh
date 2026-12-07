#!/usr/bin/env bash
set -euo pipefail

# Runner unificado de la Suite E2E Integral de StitchMesh 3D (EPIC-22 / SM-105)
# Uso: ./.maestro/run-all-e2e.sh [--full-only]

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
FULL_ONLY="${1:-}"

if ! command -v maestro >/dev/null 2>&1; then
  echo "ERROR: 'maestro' CLI no está instalado en PATH. Instala Maestro desde https://maestro.mobile.dev"
  exit 1
fi

FLOWS=(
  "smoke-app-launch.yaml"
  "full-e2e-01-dashboard-workspace-linter.yaml"
  "full-e2e-02-tension-viewport-assembly.yaml"
  "full-e2e-03-export-and-cloud-account.yaml"
)

if [ "$FULL_ONLY" != "--full-only" ]; then
  FLOWS+=(
    "e2e-01-project-lifecycle.yaml"
    "e2e-02-editor-linter-autofix.yaml"
    "e2e-03-tension-calibrator.yaml"
    "e2e-04-multipart-assembly.yaml"
    "e2e-05-export-workflow.yaml"
    "sm-094-room-persistence-wiring.yaml"
    "sm-095-tension-calibration-e2e.yaml"
    "sm-096-auth-and-db-integrity.yaml"
    "sm-097-peel-and-parser-e2e.yaml"
    "sm-098-technical-export-full-e2e.yaml"
    "sm-099-viewport-assembly-stability.yaml"
    "sm-100-dashboard-delete-and-sync.yaml"
  )
fi

PASSED=0
FAILED=0
FAILED_LIST=()

echo "============================================================"
echo " StitchMesh 3D — Suite E2E Integral (${#FLOWS[@]} flujos)"
echo "============================================================"

for flow in "${FLOWS[@]}"; do
  flow_path="${SCRIPT_DIR}/${flow}"
  if [ ! -f "$flow_path" ]; then
    echo "⚠️  SKIP (no existe): $flow"
    continue
  fi
  echo "▶ Ejecutando $flow ..."
  if maestro test "$flow_path"; then
    echo "✅ PASS: $flow"
    PASSED=$((PASSED + 1))
  else
    echo "❌ FAIL: $flow"
    FAILED=$((FAILED + 1))
    FAILED_LIST+=("$flow")
  fi
done

echo "============================================================"
echo " Resumen E2E: PASS=$PASSED | FAIL=$FAILED"
echo "============================================================"

if [ "$FAILED" -gt 0 ]; then
  echo "Flujos fallidos:"
  for f in "${FAILED_LIST[@]}"; do
    echo " - $f"
  done
  exit 1
fi
