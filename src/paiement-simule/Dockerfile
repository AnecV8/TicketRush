# Prestataire de paiement simulé : un seul fichier Java lancé sans compilation préalable (java Fichier.java).
FROM eclipse-temurin:21-jdk
WORKDIR /app
RUN useradd --system --uid 10001 app
COPY PaiementSimule.java .
USER app
EXPOSE 8080
HEALTHCHECK --interval=5s --timeout=3s --start-period=20s --retries=5 \
  CMD curl -fsS http://localhost:8080/sante || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "PaiementSimule.java"]
