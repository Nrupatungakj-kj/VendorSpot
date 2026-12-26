# Stage 1: Multi-module Maven build (svp-core + svp-web)
FROM maven:3.9.9-eclipse-temurin-17 AS builder
WORKDIR /build

COPY pom.xml .
COPY svp-core/pom.xml svp-core/pom.xml
COPY svp-web/pom.xml svp-web/pom.xml

# Copy main source only (excludes test resources and local db.properties)
COPY svp-core/src/main svp-core/src/main
COPY svp-web/src/main svp-web/src/main

RUN mvn -B -pl svp-web -am clean package -DskipTests

# Stage 2: Slim JRE 17 runtime image tuned for 512 MB RAM containers
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app

RUN addgroup -S appgroup && adduser -S appuser -G appgroup \
    && mkdir -p /app/ml/artifacts

COPY --from=builder /build/svp-web/target/street-vendor-permit-system-*.jar /app/app.jar
COPY ml/artifacts/category_demand_export.json /app/ml/artifacts/category_demand_export.json
COPY ml/artifacts/slot_demand_export.json /app/ml/artifacts/slot_demand_export.json

RUN chown -R appuser:appgroup /app

USER appuser

EXPOSE 8080

ENV SPRING_PROFILES_ACTIVE=mysql \
    APP_AI_CATEGORY_DEMAND_EXPORT_PATH=/app/ml/artifacts/category_demand_export.json \
    APP_AI_SLOT_DEMAND_EXPORT_PATH=/app/ml/artifacts/slot_demand_export.json

# Spring Boot binds to server.port=${PORT:8080}
ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:MaxRAMPercentage=55.0", "-XX:+UseSerialGC", "-Xss256k", "-jar", "/app/app.jar"]
