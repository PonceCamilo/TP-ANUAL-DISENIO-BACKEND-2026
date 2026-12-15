FROM maven:3.9.9-eclipse-temurin-21 AS build

WORKDIR /app
COPY . .
RUN mvn -pl servicio-broker-logistica -am package -DskipTests

FROM eclipse-temurin:21-jre

WORKDIR /app
# Entrega 7: curl para el healthcheck del contenedor (la imagen base no lo trae).
RUN apt-get update && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*
COPY --from=build /app/servicio-broker-logistica/target/servicio-broker-logistica-0.0.1-SNAPSHOT.jar app.jar

# 8087 API REST · 8091 Actuator (interno, no se publica)
EXPOSE 8087 8091
# Entrega 7: LIVENESS, no readiness (ver el Dockerfile de servicio-logistica).
HEALTHCHECK --interval=15s --timeout=5s --start-period=45s --retries=3 \
  CMD curl -fsS "http://localhost:${MANAGEMENT_PORT:-8087}/actuator/health/liveness" || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
