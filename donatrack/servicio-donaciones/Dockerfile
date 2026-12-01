# Build stage: se construye desde la raíz del reactor (context: .) para poder
# resolver el POM padre y las dependencias entre módulos. -am compila también
# los módulos de los que depende este servicio.
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY . .
RUN mvn -pl servicio-donaciones -am package -DskipTests

# Runtime stage: imagen liviana solo con el JRE y el jar ejecutable.
FROM eclipse-temurin:21-jre
WORKDIR /app
# Entrega 7: curl para el healthcheck (la imagen base no lo trae).
RUN apt-get update && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*
COPY --from=build /app/servicio-donaciones/target/servicio-donaciones-0.0.1-SNAPSHOT.jar app.jar
EXPOSE 8081
# Liveness en el puerto de la API: si los hilos que atienden pedidos se cuelgan, el
# chequeo no responde y autoheal reinicia el contenedor (SaludController).
HEALTHCHECK --interval=15s --timeout=5s --start-period=90s --retries=3 \
  CMD curl -fsS http://localhost:8081/actuator/health/liveness || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
