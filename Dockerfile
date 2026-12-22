# syntax=docker/dockerfile:1
# Builds the dashboard and the server into one image. Downloads are kept in build caches, so a rebuild, or one
# that a dropped connection interrupted, doesn't fetch everything again.

FROM node:22-slim AS dashboard
WORKDIR /app
COPY frontend/package.json frontend/package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci
COPY frontend/ ./
RUN npm run build

FROM eclipse-temurin:21-jdk AS server
WORKDIR /app
COPY server/.mvn/ .mvn/
COPY server/mvnw server/pom.xml ./
COPY server/src/ src/
COPY --from=dashboard /app/dist/ src/main/resources/static/
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q -DskipTests \
    -Daether.connector.http.retryHandler.count=5 -Daether.connector.http.retryHandler.requestSentEnabled=true package

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 thermaroute && mkdir -p /app/streams && chown thermaroute /app/streams
WORKDIR /app
COPY --from=server /app/target/thermaroute-server-*.jar app.jar
USER thermaroute
ENV THERMAROUTE_STREAMS_STATE=/app/streams
EXPOSE 8080
HEALTHCHECK --interval=5s --timeout=3s --start-period=90s \
  CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8080 && printf 'GET /actuator/health HTTP/1.0\\r\\n\\r\\n' >&3 && grep -q '\"UP\"' <&3"]
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=70", "-jar", "app.jar"]
