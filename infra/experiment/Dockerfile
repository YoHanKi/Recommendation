# syntax=docker/dockerfile:1
# 실험 앱 이미지 (EXP-02~). 빌드 컨텍스트는 저장소 루트, 먼저 ./gradlew :apps:api:experimentBootJar로 jar를 만든다.
# 리눅스 컨테이너에서 띄우는 이유: Pyroscope(async-profiler) 벽시계 프로파일링과 CPU·메모리 제한을 고정하려고.
FROM eclipse-temurin:25.0.5.1_2-jdk-noble

# Grafana Pyroscope 자바 에이전트 (async-profiler 4.5 내장). 버전과 체크섬을 고정한다
ADD --checksum=sha256:ad738199a90734f7b8392bae1ab892027d411acb953ef1f00cd6e8e7c669ff8f \
    https://github.com/grafana/pyroscope-java/releases/download/v2.9.2/pyroscope.jar /opt/pyroscope/pyroscope.jar

# Glowroot 에이전트 (오픈소스 APM, 내장 웹 UI 4000). 이미지에는 늘 넣지만 붙이는 것은 opt-in이다 (run.sh EXP_GLOWROOT=1 → JDK_JAVA_OPTIONS).
# 공식 측정에는 붙이지 않는다: 바이트코드를 바꾸는 에이전트가 하나 더 붙으면 결과가 흔들릴 수 있다 (DIAG-02).
# JDK의 jar 명령으로 푼다 (이미지에 unzip이 없다). 설정: 웹 UI 0.0.0.0 바인드, JDBC 바인드 값·요청 파라미터 수집 끔(개인정보)
ADD --checksum=sha256:61e49ef0eec25a74de19f5e7797c5ddeff1ab6a57e005ee1ba1de697661ebe8e \
    https://github.com/glowroot/glowroot/releases/download/v0.14.8/glowroot-0.14.8-dist.zip /tmp/glowroot.zip
RUN cd /opt && jar xf /tmp/glowroot.zip && rm /tmp/glowroot.zip
COPY infra/experiment/glowroot/admin.json infra/experiment/glowroot/config.json /opt/glowroot/

COPY apps/api/build/experiment/whik-api-experiment.jar /app/app.jar

# - MaxRAMPercentage: 컨테이너 메모리 제한의 75%를 힙으로 (나머지는 메타스페이스·스레드 스택·직접 메모리)
# - UseG1GC: 메모리 1792MB 미만이거나 CPU 1개면 JVM이 SerialGC를 고른다. 운영과 같은 GC로 고정한다
# - DebugNonSafepoints: 프로파일러가 세이프포인트 밖의 프레임도 정확히 잡게 한다
# - enable-native-access: 에이전트가 async-profiler 네이티브 라이브러리를 읽을 때 나는 JDK 경고를 끈다
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+UseG1GC -XX:+UnlockDiagnosticVMOptions -XX:+DebugNonSafepoints"
EXPOSE 8080 4000
ENTRYPOINT ["java", "--enable-native-access=ALL-UNNAMED", "-javaagent:/opt/pyroscope/pyroscope.jar", "-jar", "/app/app.jar"]
