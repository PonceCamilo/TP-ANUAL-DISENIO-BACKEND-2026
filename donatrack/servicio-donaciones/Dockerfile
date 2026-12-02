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
# Entrega 7: un usuario sin privilegios para el proceso. Si alguien lograra ejecutar
# código a través del servicio, no sería root dentro del contenedor. El servicio no
# escribe en disco salvo los temporales (/tmp, abierto a todos), y el jar le basta
# con poder leerlo.
RUN groupadd --system donatrack \
    && useradd --system --gid donatrack --no-create-home --shell /usr/sbin/nologin donatrack
COPY --from=build /app/servicio-donaciones/target/servicio-donaciones-0.0.1-SNAPSHOT.jar app.jar
USER donatrack
EXPOSE 8081
# Liveness en el puerto de la API: si los hilos que atienden pedidos se cuelgan, el
# chequeo no responde y autoheal reinicia el contenedor (SaludController).
HEALTHCHECK --interval=15s --timeout=5s --start-period=90s --retries=3 \
  CMD curl -fsS http://localhost:8081/actuator/health/liveness || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
