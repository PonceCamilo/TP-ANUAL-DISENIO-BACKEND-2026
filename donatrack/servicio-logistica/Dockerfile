FROM maven:3.9.9-eclipse-temurin-21 AS build

WORKDIR /app
COPY . .
RUN mvn -pl servicio-logistica -am package -DskipTests

FROM eclipse-temurin:21-jre

WORKDIR /app
# Entrega 7: curl para el healthcheck del contenedor (la imagen base no lo trae).
RUN apt-get update && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*
COPY --from=build /app/servicio-logistica/target/servicio-logistica-0.0.1-SNAPSHOT.jar app.jar

# 8085 API REST · 9095 gRPC (seguimiento en vivo) · 8090 Actuator (interno, no se publica)
EXPOSE 8085 9095 8090
# Entrega 7: healthcheck propio de la imagen. Usa LIVENESS (el proceso responde), no
# readiness: si Mongo o el proveedor de ruteo se caen, reiniciar Logística no los arregla
# y solo causaría un ciclo de reinicios. start-period le da tiempo a Spring a arrancar.
# Sin MANAGEMENT_PORT (Railway), Actuator está en el puerto de la API.
HEALTHCHECK --interval=15s --timeout=5s --start-period=60s --retries=3 \
  CMD curl -fsS "http://localhost:${MANAGEMENT_PORT:-8085}/actuator/health/liveness" || exit 1
# MaxRAMPercentage: la JVM respeta el límite de memoria del contenedor.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
