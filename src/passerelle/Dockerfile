# Étape 1 : construction avec Maven (aucun Maven requis sur le poste)
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q package -DskipTests

# Étape 2 : image d'exécution, JRE seul
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --uid 10001 app
COPY --from=build /build/target/agent/opentelemetry-javaagent.jar opentelemetry-javaagent.jar
COPY --from=build /build/target/app.jar app.jar
USER app

# L'agent instrumente HTTP, JDBC et Kafka sans code ; il lit les variables OTEL_* (section 8).
# Java garde 30 s l'adresse d'un service : une instance arrêtée recevait encore les requêtes pendant ce temps.
# Avec 5 s, la passerelle bascule vite sur l'instance restante (mesure de Q7, docs/rapports/charge-et-resilience.md).
ENV JAVA_TOOL_OPTIONS="-javaagent:/app/opentelemetry-javaagent.jar -XX:MaxRAMPercentage=75 -Dsun.net.inetaddr.ttl=5"

EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --start-period=40s --retries=5 \
  CMD curl -fsS http://localhost:8080/actuator/health/readiness || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]