#!/usr/bin/env bash
# Eclipse MAT(Memory Analyzer) headless로 힙 덤프 리포트를 만든다: Leak Suspects, System Overview, Top Components.
#
#   experiments/exp02-pg-in-tx/mat.sh experiments/exp02-pg-in-tx/runs/<run>/heap-return+20s.hprof
#   experiments/exp02-pg-in-tx/mat.sh <덤프> '-command=oql "SELECT ..."' org.eclipse.mat.api:query   # 질의 (두 번째부터는 인덱스를 다시 쓴다)
#
# - MAT 1.17.0 리눅스 zip을 build/tools/mat/(git 제외)에 한 번 받아 SHA-512를 확인하고 푼다
# - 실행은 리눅스 컨테이너(eclipse-temurin 25 JDK, 실험 앱과 같은 이미지 계열)에서 한다. MAT 1.17은 Java 21 이상이 필요하다
# - 결과(인덱스 *.index, 리포트 *_Leak_Suspects.zip 등)는 덤프 옆(runs/ 아래, git 제외)에 생긴다.
#   리포트 HTML에는 객체 필드 값(문자열)이 보일 수 있다. 캡처 전에 개인정보가 없는지 확인한다 (메모리 분석 가이드 7장)
set -euo pipefail
export MSYS_NO_PATHCONV=1

HPROF="${1:?힙 덤프 파일(.hprof)을 주세요}"
MAT_XMX="${MAT_XMX:-4g}"
MAT_BUILD=1.17.0.20260601
MAT_ZIP="MemoryAnalyzer-${MAT_BUILD}-linux.gtk.x86_64.zip"
# https://www.eclipse.org/downloads/sums.php?file=/mat/1.17.0/rcp/<zip>&type=sha512 와 같은 값
MAT_SHA512=a4127c587d425cbe7167873fdc1337950ee7c01bf15dd429b6ad3f26e8ba3bbd0aee9a693aff60f25d6068c9e817b1de617ac94c85ece15a48fda17c1b9b12cd
IMAGE=eclipse-temurin:25.0.5.1_2-jdk-noble

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
CACHE="$ROOT/build/tools/mat"
if [ ! -d "$CACHE/mat" ]; then
  mkdir -p "$CACHE"
  echo "MAT ${MAT_BUILD} 내려받기"
  curl -fsSL -o "$CACHE/$MAT_ZIP" "https://download.eclipse.org/mat/1.17.0/rcp/$MAT_ZIP"
  echo "$MAT_SHA512  $CACHE/$MAT_ZIP" | sha512sum -c -
  (cd "$CACHE" && unzip -q "$MAT_ZIP" && rm "$MAT_ZIP")
fi

DUMP_DIR="$(cd "$(dirname "$HPROF")" && pwd)"
DUMP_NAME="$(basename "$HPROF")"
shift
if [ "$#" -eq 0 ]; then set -- org.eclipse.mat.api:suspects org.eclipse.mat.api:overview org.eclipse.mat.api:top_components; fi
# ParseHeapDump.sh는 네이티브 런처(MemoryAnalyzer)를 쓴다. 컨테이너에 GTK가 없어도 되게 equinox 런처 jar를 java로 직접 실행한다
# 리포트·질의 인자는 컨테이너 bash의 "$@"로 그대로 넘긴다 (따옴표가 깨지지 않게)
docker run --rm -m 6g -v "$CACHE/mat:/mat" -v "$DUMP_DIR:/dump" -w /dump -e MAT_XMX="$MAT_XMX" "$IMAGE" bash -c \
  'exec java -Xmx"$MAT_XMX" -jar /mat/plugins/org.eclipse.equinox.launcher_*.jar -consolelog -nosplash -data /tmp/mat-workspace -application org.eclipse.mat.api.parse "$@"' \
  _ "/dump/$DUMP_NAME" "$@"
ls -la "$DUMP_DIR" | grep -E "${DUMP_NAME%.hprof}.*\.zip" || true
