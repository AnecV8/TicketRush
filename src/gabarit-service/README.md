# Gabarit de service

Point de départ commun des services Java de TicketRush ([ADR 0003](../../docs/adr/0003-stack-technique.md)) : Spring Boot, agent OpenTelemetry, healthcheck et fonction de fitness ArchUnit.

## Contenu

| Élément                      | Rôle                                                                                     |
|------------------------------|------------------------------------------------------------------------------------------|
| `domaine/`                   | Objets métier en Java pur, sans Spring                                                   |
| `application/`               | Cas d'utilisation                                                                        |
| `infrastructure/`            | Adaptateurs : web, base, Kafka                                                           |
| `ArchitectureTest`           | Vérifie le sens des dépendances entre ces paquets (Q10), lancé par `mvn verify` et en CI |
| `Dockerfile`                 | Image avec l'agent OpenTelemetry, configuré par les variables `OTEL_*` (section 8)       |
| `/actuator/health/readiness` | Sonde utilisée par le healthcheck Docker                                                 |

## Lancer le gabarit

```powershell
mvn verify
docker compose up -d --build --wait gabarit
curl.exe http://localhost:8099/api/gabarit/ping
```

Dans Grafana (http://localhost:3000), Explore → Tempo, service `gabarit` : la trace de la requête apparaît.

## Créer un service à partir du gabarit

1. Copier `src/gabarit-service` vers `src/<module>`, par exemple `src/reservation`.
2. Dans `pom.xml`, changer `artifactId`, `name` et `description`.
3. Renommer le paquet `fr.esgi.ticketrush.gabarit` en `fr.esgi.ticketrush.<module>` et `GabaritApplication` en `<Module>Application` (IntelliJ : Refactor → Rename).
4. Dans `application.yaml`, changer `spring.application.name`.
5. Remplacer l'exemple `ping` par le code du module, en gardant `ArchitectureTest`.
6. Dans `docker-compose.yml`, copier le bloc `gabarit` : retirer `profiles`, changer `build`, `OTEL_SERVICE_NAME` et le port hôte.
7. Dans `.github/workflows/ci.yml`, ajouter le dossier du module dans `matrix.service`.