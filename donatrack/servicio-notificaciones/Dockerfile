# Build stage: se construye desde la raíz del reactor (context: .) para poder
# resolver el POM padre y las dependencias entre módulos. -am compila también
# los módulos de los que depende este servicio.
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY . .
RUN mvn -pl servicio-notificaciones -am package -DskipTests

# Runtime stage: imagen liviana solo con el JRE y el jar ejecutable.
FROM eclipse-temurin:21-jre
WORKDIR /app
# Entrega 7: curl para el healthcheck del contenedor (la imagen base no lo trae).
RUN apt-get update && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*
COPY --from=build /app/servicio-notificaciones/target/servicio-notificaciones-0.0.1-SNAPSHOT.jar app.jar
# 8084 API REST · 9094 gRPC · 8089 Actuator (interno, no se publica en el compose)
EXPOSE 8084 9094 8089
# Entrega 7: healthcheck propio de la imagen. Usa LIVENESS (el proceso responde), no readiness:
# si la base o RabbitMQ se caen, reiniciar este servicio no las arregla y solo causaría un
# ciclo de reinicios. Readiness queda para saber si puede atender pedidos.
# start-period le da tiempo a Spring a arrancar antes de empezar a contar fallas.
HEALTHCHECK --interval=15s --timeout=5s --start-period=60s --retries=3 \
  CMD curl -fsS http://localhost:8089/actuator/health/liveness || exit 1
# MaxRAMPercentage: la JVM respeta el límite de memoria del contenedor.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
