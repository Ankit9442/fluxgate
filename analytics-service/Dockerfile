# syntax=docker/dockerfile:1
# Build from the repository root: docker build -f analytics-service/Dockerfile .

FROM maven:3.10.2-eclipse-temurin-21 AS build
WORKDIR /src
# Every module's POM is needed, because the parent lists them all
COPY pom.xml ./
COPY common/pom.xml common/
COPY ssrf-guard/pom.xml ssrf-guard/
COPY gateway/pom.xml gateway/
COPY user-service/pom.xml user-service/
COPY analytics-service/pom.xml analytics-service/
COPY common/src common/src
COPY ssrf-guard/src ssrf-guard/src
COPY analytics-service/src analytics-service/src
# Tests need Docker and run in CI, not while building the image
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -ntp -pl analytics-service -am package -Dmaven.test.skip=true \
    && cp analytics-service/target/analytics-service-*.jar /app.jar \
    && java -Djarmode=tools -jar /app.jar extract --layers --destination /layers

FROM eclipse-temurin:21-jre
WORKDIR /app
# Least often changed first, so that a code change rebuilds only the last layer
COPY --from=build /layers/dependencies/ ./
COPY --from=build /layers/spring-boot-loader/ ./
COPY --from=build /layers/snapshot-dependencies/ ./
COPY --from=build /layers/application/ ./
USER 10001:10001
EXPOSE 8082
HEALTHCHECK --interval=10s --timeout=5s --start-period=60s --retries=6 \
    CMD curl -fsS http://127.0.0.1:8082/actuator/health || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
