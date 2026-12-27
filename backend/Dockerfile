# One image per service: docker build --build-arg SERVICE_NAME=products -t auction-products .
FROM maven:3.10.2-eclipse-temurin-27 AS builder
ARG SERVICE_NAME
WORKDIR /app
COPY . .
# A cache mount keeps the downloaded dependencies between builds
RUN --mount=type=cache,target=/root/.m2 \
    mvn -q -B -ntp -pl "${SERVICE_NAME:?build with --build-arg SERVICE_NAME=...}" -am -Dmaven.test.skip=true package \
    && mv "${SERVICE_NAME}/target/${SERVICE_NAME}-service-1.0.0.jar" app.jar \
    && java -Djarmode=tools -jar app.jar extract --layers --launcher --destination layers

FROM eclipse-temurin:21-jre
RUN apt-get update && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* && useradd --system --uid 10001 appuser
WORKDIR /app
# Dependencies change rarely, so a release only ships the last, small layer
COPY --from=builder /app/layers/dependencies/ ./
COPY --from=builder /app/layers/spring-boot-loader/ ./
COPY --from=builder /app/layers/snapshot-dependencies/ ./
COPY --from=builder /app/layers/application/ ./
USER appuser

# Health and metrics, on the same port in every image. Do not publish it
ENV MANAGEMENT_PORT=8081 SPRING_PROFILES_ACTIVE=prod
HEALTHCHECK --interval=10s --timeout=5s --start-period=60s --retries=3 \
    CMD curl -fsS "http://localhost:${MANAGEMENT_PORT}/actuator/health/readiness" > /dev/null || exit 1

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-XX:+ExitOnOutOfMemoryError", "org.springframework.boot.loader.launch.JarLauncher"]
