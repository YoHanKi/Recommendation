#!/usr/bin/env bash
# EXP-02 한 조건 실행: 데이터 초기화 → 실험 앱 재기동(조건 반영) → 시드 → 워밍업 → 본 부하(k6) + 1초 간격 DB 스냅숏 + 스레드 덤프.
#
#   experiments/exp02-pg-in-tx/run.sh <A|B|C|C-NS|D|B-OSIV>
#
# 환경변수로 바꾸는 값 (기본값):
#   N=20 WARMUP_RETURNS=2 EXTRA_DEVICES=50     시드 규모 (동시 반납 수, 워밍업 반납 수, 대여와 상관없는 기기 수)
#   PG_DELAY_MS=25000                          가짜 PG 승인 지연 (Feign 응답 대기 30초. 35000이면 시간 초과)
#   NEARBY_RPS=20 REPORT_RPS=20                배경 트래픽
#   PRE_VUS=1000 MAX_VUS=1500                   k6 시나리오별로 미리 만들 VU, 상한 (k6/load.js 주석 참고)
#   RETURN_AT=30 DURATION=150                  반납을 보내는 시각(초), 배경 트래픽 길이(초)
#   CB=on                                      서킷 브레이커: on(운영 설정 그대로) | off(창 1000건으로 늘려 사실상 열리지 않게)
#   SKIP_BUILD=0                               1이면 jar·이미지 빌드를 건너뛴다 (같은 커밋으로 조건만 바꿔 돌릴 때)
#   STOP_AFTER=0                               1이면 끝나고 실험 앱·가짜 PG를 내린다
#
# 메모리 관측 (opt-in. 기본은 모두 꺼서 공식 EXP-02 조건 그대로다. 켠 실행은 공식 수치에 섞지 않는다. DIAG-02)
#   EXP_ALLOC=0          1이면 Pyroscope 할당 프로파일(alloc 512k + live)을 켠다. 프로파일 라벨 alloc=512k-live
#   EXP_GLOWROOT=0       1이면 Glowroot 에이전트를 붙인다 (UI http://localhost:4000). 바이트코드 계측이 하나 더 붙는다
#   EXP_HISTO=           반납 기준 초 목록(쉼표, 음수는 반납 전). 그 시각에 jcmd GC.class_histogram (Full GC를 일으킨다)
#   EXP_HEAPDUMP_AT=     반납 기준 초. 그 시각에 jcmd GC.heap_dump (살아 있는 객체만. 덤프하는 동안 애플리케이션이 멈춘다)
#   EXP_JFR=0            1이면 본 부하 동안 JFR 기록 (settings=profile, path-to-gc-roots=true)
#   힙 덤프(.hprof)·JFR(.jfr)은 runs/ 아래(git 제외)에만 둔다. 복호화된 개인정보가 담길 수 있다 (메모리 분석 가이드 7장)
#
# 결과: experiments/exp02-pg-in-tx/runs/<시각>-<조건>[-alloc|-glowroot|-histo|-dump|-jfr]/ (git 제외. 요약은 EXP·DIAG 문서에 옮긴다)
set -euo pipefail

# Git Bash(MSYS)가 /로 시작하는 인자·환경변수 값을 Windows 경로로 바꾸지 않게 한다 (study-log Phase 3 트러블슈팅)
export MSYS_NO_PATHCONV=1
export MSYS2_ARG_CONV_EXCL='*'
export MSYS2_ENV_CONV_EXCL='WHIK_;EXP_'

CONDITION="${1:?조건을 주세요: A | B | C | C-NS | D | B-OSIV}"
CONDITION="${CONDITION/+/-}"
case "$CONDITION" in
  A | B | C | D) VARIANT="$CONDITION"; OSIV=false ;;
  C-NS) VARIANT=C_NS; OSIV=false ;;
  B-OSIV) VARIANT=B; OSIV=true ;;
  *) echo "알 수 없는 조건: $CONDITION" >&2; exit 2 ;;
esac

N="${N:-20}"
WARMUP_RETURNS="${WARMUP_RETURNS:-2}"
EXTRA_DEVICES="${EXTRA_DEVICES:-50}"
PG_DELAY_MS="${PG_DELAY_MS:-25000}"
NEARBY_RPS="${NEARBY_RPS:-20}"
REPORT_RPS="${REPORT_RPS:-20}"
PRE_VUS="${PRE_VUS:-1000}"
MAX_VUS="${MAX_VUS:-1500}"
RETURN_AT="${RETURN_AT:-30}"
DURATION="${DURATION:-150}"
CB="${CB:-on}"
SKIP_BUILD="${SKIP_BUILD:-0}"
STOP_AFTER="${STOP_AFTER:-0}"
EXP_ALLOC="${EXP_ALLOC:-0}"
EXP_GLOWROOT="${EXP_GLOWROOT:-0}"
EXP_HISTO="${EXP_HISTO:-}"
EXP_HEAPDUMP_AT="${EXP_HEAPDUMP_AT:-}"
EXP_JFR="${EXP_JFR:-0}"
MEM_TAGS=""
[ "$EXP_ALLOC" = 1 ] && MEM_TAGS="$MEM_TAGS-alloc"
[ "$EXP_GLOWROOT" = 1 ] && MEM_TAGS="$MEM_TAGS-glowroot"
[ -n "$EXP_HISTO" ] && MEM_TAGS="$MEM_TAGS-histo"
[ -n "$EXP_HEAPDUMP_AT" ] && MEM_TAGS="$MEM_TAGS-dump"
[ "$EXP_JFR" = 1 ] && MEM_TAGS="$MEM_TAGS-jfr"

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT"
EXP_DIR=experiments/exp02-pg-in-tx
RUN_ID="$(date +%Y%m%d-%H%M%S)-${CONDITION}${MEM_TAGS}"
RUN_DIR="$EXP_DIR/runs/$RUN_ID"
K6_RUN_DIR="/experiments/exp02-pg-in-tx/runs/$RUN_ID" # k6 컨테이너 안 경로 (./experiments → /experiments)
API=http://localhost:8081
WIREMOCK=http://localhost:8089
mkdir -p "$RUN_DIR"

log() { echo "[$(date +%H:%M:%S)] $*" | tee -a "$RUN_DIR/run.log"; }
now_ms() { date +%s%3N; }
iso() { date -u +%Y-%m-%dT%H:%M:%S.%3NZ; }
dc() { docker compose "$@"; }
dce() { docker compose --profile experiment "$@"; }
psql_whik() { dc exec -T postgres psql -U whik -d "$1" -v ON_ERROR_STOP=1 "${@:2}"; }

log "EXP-02 조건=$CONDITION (variant=$VARIANT, open-in-view=$OSIV), run=$RUN_ID"

# 1. 빌드 (실험 jar → 이미지)
if [ "$SKIP_BUILD" != 1 ]; then
  log "실험 jar·이미지 빌드"
  ./gradlew -q :apps:api:experimentBootJar
  dce build -q api-exp
fi

# 2. 기본 인프라 (PostgreSQL, 관측, postgres-exporter)
dc up -d postgres lgtm postgres-exporter >/dev/null 2>&1
for _ in $(seq 1 60); do
  [ "$(docker inspect -f '{{.State.Health.Status}}' "$(dc ps -q lgtm)")" = healthy ] && break
  sleep 2
done

# 3. 실험 앱을 내리고 실험 DB를 새로 만든다 (Flyway가 기동 때 스키마를 만든다)
dce rm -sf api-exp >/dev/null 2>&1 || true
psql_whik whik -q -c "drop database if exists whik_exp with (force)" -c "create database whik_exp"

# 4. 가짜 PG: 매핑을 파일 기본값으로 되돌리고, 시드·워밍업 동안 승인 지연을 0으로
dce up -d wiremock-pg >/dev/null 2>&1
for _ in $(seq 1 30); do curl -sf "$WIREMOCK/__admin/health" >/dev/null && break; sleep 1; done
set_pg_delay() {
  curl -sf -X POST "$WIREMOCK/__admin/mappings/reset" >/dev/null
  curl -sf -X POST "$WIREMOCK/__admin/mappings" -H 'Content-Type: application/json' -d @- >/dev/null <<JSON
{
  "name": "run.sh가 올린 승인 스텁 (지연 $1 ms)",
  "priority": 1,
  "request": { "method": "POST", "urlPathPattern": "/v1/billing/[^/]+" },
  "response": {
    "status": 200,
    "fixedDelayMilliseconds": $1,
    "headers": { "Content-Type": "application/json" },
    "body": "{\"paymentKey\":\"pk_exp_{{randomValue length=20 type='ALPHANUMERIC'}}\",\"orderId\":\"{{jsonPath request.body '\$.orderId'}}\",\"status\":\"DONE\",\"totalAmount\":{{jsonPath request.body '\$.amount'}},\"balanceAmount\":{{jsonPath request.body '\$.amount'}} }",
    "transformers": ["response-template"]
  }
}
JSON
}
set_pg_delay 0

# 5. 실험 앱 기동. 암호화 키는 실행마다 새로 만들고 버린다 (저장하지 않는다)
gen_key() { local k; while :; do k="$(openssl rand -base64 32)"; [ "${k:0:1}" != / ] && { echo "$k"; return; }; done; }
export WHIK_CRYPTO_KEY_V1="$(gen_key)" WHIK_CRYPTO_BLIND_INDEX_KEY="$(gen_key)"
export EXP_VARIANT="$VARIANT" EXP_OSIV="$OSIV" EXP_RUN_ID="$RUN_ID"
if [ "$CB" = off ]; then
  export EXP_SPRING_JSON='{"resilience4j.circuitbreaker.instances.toss-payments.sliding-window-size":1000,"resilience4j.circuitbreaker.instances.toss-payments.minimum-number-of-calls":1000}'
else
  export EXP_SPRING_JSON='{}'
fi
# 메모리 관측 스위치. 기본값이면 compose에 빈 값이 들어가 공식 조건과 같다
export EXP_PYROSCOPE_ALLOC="" EXP_PYROSCOPE_ALLOC_LIVE=false EXP_EXTRA_LABELS="" EXP_JDK_JAVA_OPTIONS=""
if [ "$EXP_ALLOC" = 1 ]; then
  export EXP_PYROSCOPE_ALLOC=512k EXP_PYROSCOPE_ALLOC_LIVE=true EXP_EXTRA_LABELS=",alloc=512k-live"
fi
if [ "$EXP_GLOWROOT" = 1 ]; then
  export EXP_JDK_JAVA_OPTIONS="-javaagent:/opt/glowroot/glowroot.jar"
fi
if [ -n "$MEM_TAGS" ]; then
  log "메모리 관측: alloc=$EXP_ALLOC glowroot=$EXP_GLOWROOT histo=[$EXP_HISTO] heapdump=[$EXP_HEAPDUMP_AT] jfr=$EXP_JFR"
fi
log "실험 앱 기동"
dce up -d --no-build --force-recreate api-exp >/dev/null 2>&1
for i in $(seq 1 90); do
  curl -sf "$API/actuator/health/readiness" >/dev/null && break
  [ "$i" = 90 ] && { log "실험 앱이 뜨지 않음"; dce logs --tail 80 api-exp; exit 1; }
  sleep 2
done
docker logs "$(dce ps -q api-exp)" 2>&1 | grep -E "EXP-02|Profiling started|Started |Glowroot|JDK_JAVA_OPTIONS" | tee -a "$RUN_DIR/run.log" || true

# 6. 시드 (운영 API로) → 결과 ID를 DB에서 뽑아 seed.json으로
log "시드: 대여 $N + 워밍업 $WARMUP_RETURNS, 추가 기기 $EXTRA_DEVICES"
k6() { dce run --rm -T k6 "$@"; }
k6 run -q --summary-mode=disabled -e N="$N" -e WARMUP_RETURNS="$WARMUP_RETURNS" -e EXTRA_DEVICES="$EXTRA_DEVICES" \
  exp02-pg-in-tx/k6/seed.js >>"$RUN_DIR/run.log" 2>&1
psql_whik whik_exp -At -c "
  with r as (select id, member_id, row_number() over (order by id) as rn from rentals where status = 'ACTIVE')
  select json_build_object(
    'warmupRentals', coalesce((select json_agg(json_build_object('rentalId', id, 'memberId', member_id) order by id) from r where rn <= $WARMUP_RETURNS), '[]'),
    'rentals', coalesce((select json_agg(json_build_object('rentalId', id, 'memberId', member_id) order by id) from r where rn > $WARMUP_RETURNS), '[]'),
    'devices', coalesce((select json_agg(id order by id) from devices where status = 'AVAILABLE'), '[]'))" >"$RUN_DIR/seed.json"

# 7. 워밍업: 대상 API 시계열을 만들어 둔다 (PG 지연 0)
log "워밍업"
k6 run -q --summary-mode=disabled -e SEED_FILE="$K6_RUN_DIR/seed.json" exp02-pg-in-tx/k6/warmup.js >>"$RUN_DIR/run.log" 2>&1
sleep 5
set_pg_delay "$PG_DELAY_MS"
log "가짜 PG 승인 지연 ${PG_DELAY_MS}ms"

# 8. 1초 간격 DB 스냅숏 (pg_stat_activity, pg_locks). 개발 DB(whik)에 붙어 실험 DB(whik_exp) 세션만 본다
SAMPLE_SECS=$((DURATION + 15))
ACTIVITY_SQL="select to_char(clock_timestamp() at time zone 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS.MS\"Z\"') as sampled_at, pid, application_name, state, to_char(xact_start at time zone 'UTC', 'HH24:MI:SS.MS') as xact_start, to_char(state_change at time zone 'UTC', 'HH24:MI:SS.MS') as state_change, round(extract(epoch from clock_timestamp() - xact_start)::numeric, 3) as xact_age_s, wait_event_type, wait_event, left(regexp_replace(query, '\\s+', ' ', 'g'), 160) as query from pg_stat_activity where datname = 'whik_exp' and backend_type = 'client backend' order by pid"
LOCKS_SQL="select to_char(clock_timestamp() at time zone 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS.MS\"Z\"') as sampled_at, l.pid, l.locktype, l.mode, l.granted, l.relation, l.transactionid, a.state from pg_locks l join pg_stat_activity a on a.pid = l.pid where a.datname = 'whik_exp' and l.locktype <> 'virtualxid' order by l.pid"
sample_loop() { # $1 = 파일, $2 = SQL
  psql_whik whik --csv -c "$2 limit 0" >"$1"
  dc exec -T postgres bash -c "for i in \$(seq 1 $SAMPLE_SECS); do psql -U whik -d whik --csv -t -c \"\$0\"; sleep 1; done" "$2" >>"$1" 2>/dev/null
}
sample_loop "$RUN_DIR/pg_stat_activity.csv" "$ACTIVITY_SQL" &
SAMPLER1=$!
sample_loop "$RUN_DIR/pg_locks.csv" "$LOCKS_SQL" &
SAMPLER2=$!
# 부하 생성기(k6)가 병목이 아닌지 보려고 컨테이너 CPU·메모리도 남긴다 (docker stats 한 번에 1~2초 걸린다)
stats_loop() {
  echo "sampled_at,container,cpu_percent,mem_usage" >"$RUN_DIR/docker-stats.csv"
  local end=$(( $(date +%s) + SAMPLE_SECS ))
  while [ "$(date +%s)" -lt "$end" ]; do
    docker stats --no-stream --format "{{.Name}},{{.CPUPerc}},{{.MemUsage}}" | grep -E "k6|api-exp|postgres-1|lgtm" | sed "s/^/$(iso),/" >>"$RUN_DIR/docker-stats.csv" || true
  done
}
stats_loop &
SAMPLER3=$!

# 9. 스레드 덤프: 반납 후 5초, 20초, 35초
# actuator(/actuator/threaddump)는 쓰지 않는다. 요청 스레드 200개가 모두 막히면 덤프 요청도 같은 Tomcat 큐에서 기다려
# 늦게 찍힌다 (A 조건 시험 실행에서 +20초 덤프가 52초에 찍혔다). jcmd는 JVM에 직접 붙으므로 HTTP와 상관없다
API_CONTAINER="$(dce ps -q api-exp)"
thread_dump() { # $1 = 반납 기준 초
  sleep $((RETURN_AT + $1))
  echo "$(iso) threaddump return+${1}s 요청" >>"$RUN_DIR/run.log"
  docker exec "$API_CONTAINER" jcmd 1 Thread.print -l >"$RUN_DIR/threaddump-return+${1}s.txt" 2>/dev/null
  echo "$(iso) threaddump return+${1}s 완료" >>"$RUN_DIR/run.log"
}
for t in 5 20 35; do thread_dump "$t" & done

# 9-1. 메모리 관측 (opt-in). 시각은 스레드 덤프처럼 본 부하 시작 기준이다 (k6 기동만큼 약 1초 어긋난다)
class_histogram() { # $1 = 반납 기준 초 (음수는 반납 전)
  sleep $((RETURN_AT + $1))
  local tag
  if [ "$1" -ge 0 ]; then tag="return+${1}s"; else tag="return${1}s"; fi
  echo "$(iso) class_histogram $tag 요청" >>"$RUN_DIR/run.log"
  docker exec "$API_CONTAINER" jcmd 1 GC.class_histogram >"$RUN_DIR/histo-$tag.txt" 2>/dev/null
  echo "$(iso) class_histogram $tag 완료" >>"$RUN_DIR/run.log"
}
if [ -n "$EXP_HISTO" ]; then
  for t in ${EXP_HISTO//,/ }; do class_histogram "$t" & done
fi
heap_dump() { # $1 = 반납 기준 초
  sleep $((RETURN_AT + $1))
  echo "$(iso) heap_dump return+${1}s 요청" >>"$RUN_DIR/run.log"
  docker exec "$API_CONTAINER" jcmd 1 GC.heap_dump /tmp/heap.hprof >>"$RUN_DIR/run.log" 2>&1
  echo "$(iso) heap_dump return+${1}s 완료" >>"$RUN_DIR/run.log"
  docker cp "$API_CONTAINER:/tmp/heap.hprof" "$RUN_DIR/heap-return+${1}s.hprof" >/dev/null
  docker exec "$API_CONTAINER" rm -f /tmp/heap.hprof
}
if [ -n "$EXP_HEAPDUMP_AT" ]; then heap_dump "$EXP_HEAPDUMP_AT" & fi
if [ "$EXP_JFR" = 1 ]; then
  docker exec "$API_CONTAINER" jcmd 1 JFR.start name=exp02 settings=profile path-to-gc-roots=true filename=/tmp/exp02.jfr >>"$RUN_DIR/run.log" 2>&1
fi

# 10. 본 부하
START_ISO="$(iso)"; START_MS="$(now_ms)"
log "본 부하 시작 (반납 ${N}건 at +${RETURN_AT}s, 주변 조회 ${NEARBY_RPS}rps, 위치 보고 ${REPORT_RPS}rps, ${DURATION}s)"
set +e
k6 run -q --summary-export "$K6_RUN_DIR/k6-summary.json" --out "csv=$K6_RUN_DIR/k6-requests.csv.gz" \
  --system-tags status,method,name,scenario,expected_response,error_code \
  -e SEED_FILE="$K6_RUN_DIR/seed.json" -e N="$N" -e NEARBY_RPS="$NEARBY_RPS" -e REPORT_RPS="$REPORT_RPS" \
  -e PRE_VUS="$PRE_VUS" -e MAX_VUS="$MAX_VUS" \
  -e RETURN_AT="${RETURN_AT}s" -e DURATION="${DURATION}s" \
  exp02-pg-in-tx/k6/load.js 2>&1 | tee "$RUN_DIR/k6-stdout.txt"
set -e
END_ISO="$(iso)"; END_MS="$(now_ms)"
log "본 부하 끝"
wait "$SAMPLER1" "$SAMPLER2" "$SAMPLER3" 2>/dev/null || true
wait
if [ "$EXP_JFR" = 1 ]; then
  docker exec "$API_CONTAINER" jcmd 1 JFR.stop name=exp02 >>"$RUN_DIR/run.log" 2>&1
  docker cp "$API_CONTAINER:/tmp/exp02.jfr" "$RUN_DIR/exp02.jfr" >/dev/null
fi

# 11. 끝난 뒤 상태: 결제·대여 상태 분포, 관계 이름표(pg_locks.relation → 이름)
sleep 5
{
  echo "# 결제 상태"; psql_whik whik_exp -c "select status, count(*) from payments group by 1 order by 1"
  echo "# 대여 상태"; psql_whik whik_exp -c "select status, count(*) from rentals group by 1 order by 1"
  echo "# PG 요청 기록 상태"; psql_whik whik_exp -c "select type, status, count(*) from pg_transactions group by 1, 2 order by 1, 2"
} >"$RUN_DIR/db-after.txt" 2>&1 || true
psql_whik whik_exp --csv -c "select oid, relname from pg_class where relnamespace = 'public'::regnamespace" >"$RUN_DIR/relations.csv"

# 12. 실행 정보 (Grafana 시간 범위용 시각 포함)
# k6 컨테이너가 뜨는 시간만큼 실제 시작이 늦다. k6 요청 기록(초 단위, 응답 완료 시각)의 첫 요청 시각으로 보정한다
K6_FIRST_SEC="$(gzip -dc "$RUN_DIR/k6-requests.csv.gz" 2>/dev/null | awk -F, 'NR == 1 { for (i = 1; i <= NF; i++) { if ($i == "timestamp") t = i; if ($i == "metric_name") m = i }; next } $m == "http_reqs" { print $t; exit }' || true)"
K6_START_MS=$(( ${K6_FIRST_SEC:-0} > 0 ? ${K6_FIRST_SEC:-0} * 1000 : START_MS ))
RETURN_MS=$((K6_START_MS + RETURN_AT * 1000))
cat >"$RUN_DIR/meta.json" <<JSON
{
  "experiment": "EXP-02",
  "runId": "$RUN_ID",
  "condition": "$CONDITION",
  "variant": "$VARIANT",
  "openInView": $OSIV,
  "circuitBreaker": "$CB",
  "memory": { "alloc": $([ "$EXP_ALLOC" = 1 ] && echo '"512k-live"' || echo null), "glowroot": $([ "$EXP_GLOWROOT" = 1 ] && echo '"0.14.8"' || echo null),
              "histogramAt": "$EXP_HISTO", "heapDumpAt": "$EXP_HEAPDUMP_AT", "jfr": $([ "$EXP_JFR" = 1 ] && echo true || echo false) },
  "commit": "$(git rev-parse --short HEAD)$(git diff --quiet HEAD -- apps infra experiments || echo '-dirty')",
  "params": { "n": $N, "warmupReturns": $WARMUP_RETURNS, "extraDevices": $EXTRA_DEVICES, "pgDelayMs": $PG_DELAY_MS,
              "nearbyRps": $NEARBY_RPS, "reportRps": $REPORT_RPS, "preVus": $PRE_VUS, "maxVus": $MAX_VUS, "returnAtSec": $RETURN_AT, "durationSec": $DURATION },
  "start": "$START_ISO", "end": "$END_ISO",
  "startMs": $START_MS, "endMs": $END_MS, "k6StartMs": $K6_START_MS, "returnAtMs": $RETURN_MS,
  "grafana": "http://localhost:3000/d/exp02-pool?from=$((START_MS - 10000))&to=$((END_MS + 10000))",
  "env": { "app": "docker cpus=2 mem=2g (compose.yaml api-exp)", "image": "eclipse-temurin:25.0.5.1_2-jdk-noble", "pyroscopeAgent": "2.9.2",
           "k6": "grafana/k6:1.8.3", "wiremock": "wiremock/wiremock:3.13.2", "postgres": "postgres:18" }
}
JSON
log "결과: $RUN_DIR"
log "Grafana: http://localhost:3000/d/exp02-pool?from=$((START_MS - 10000))&to=$((END_MS + 10000))"

if [ "$STOP_AFTER" = 1 ]; then
  dce stop api-exp wiremock-pg >/dev/null 2>&1
  log "실험 앱·가짜 PG를 내렸다"
fi
