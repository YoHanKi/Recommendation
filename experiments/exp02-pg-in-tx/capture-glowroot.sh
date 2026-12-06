#!/usr/bin/env bash
# Glowroot 화면을 반납 시각 기준으로 찍는다 (DIAG-02). run.sh EXP_GLOWROOT=1과 함께 다른 터미널에서 띄운다.
#
#   EXP_GLOWROOT=1 SKIP_BUILD=1 experiments/exp02-pg-in-tx/run.sh A &
#   experiments/exp02-pg-in-tx/capture-glowroot.sh            # 가장 최근 *-glowroot 실행을 기다린다
#
# 시점: before = 반납 25초 전, peak = 반납 +15초, after = 반납 +90초 (고갈은 반납 후 약 56초에 풀린다).
# 히스토그램 화면을 열 때마다 Glowroot가 GC.class_histogram을 불러 Full GC가 한 번씩 난다 (측정값이 아닌 관찰용 실행이라 허용).
set -euo pipefail
export MSYS_NO_PATHCONV=1
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
EXP_DIR="$ROOT/experiments/exp02-pg-in-tx"
RETURN_AT="${RETURN_AT:-30}"

# 새 실행 폴더가 생기고 본 부하가 시작될 때까지 기다린다
started="$(date +%s)"
while :; do
  RUN="$(ls -d "$EXP_DIR"/runs/*-glowroot 2>/dev/null | tail -1 || true)"
  if [ -n "$RUN" ] && [ "$(stat -c %Y "$RUN")" -ge "$((started - 120))" ] && grep -q "본 부하 시작" "$RUN/run.log" 2>/dev/null; then break; fi
  sleep 0.5
done
t0="$(date +%s)"
echo "본 부하 시작 감지: $RUN"
shoot() { # $1 = 시점 이름, $2 = 반납 기준 초
  local wait=$(( t0 + RETURN_AT + $2 - $(date +%s) ))
  [ "$wait" -gt 0 ] && sleep "$wait"
  echo "$(date -u +%Y-%m-%dT%H:%M:%S.%3NZ) glowroot 캡처 $1 (반납 ${2}초) 시작" | tee -a "$RUN/run.log"
  (cd "$ROOT/tools/capture" && node capture.mjs ../../experiments/exp02-pg-in-tx/shots-glowroot.json --var "P=$1")
  echo "$(date -u +%Y-%m-%dT%H:%M:%S.%3NZ) glowroot 캡처 $1 끝" | tee -a "$RUN/run.log"
}
shoot before -25
shoot peak 15
shoot after 90
