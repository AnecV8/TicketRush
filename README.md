# TicketRush

Projet d'architecture logicielle, ESGI M1, en trinôme.

## Lancer
docker compose up -d

- Grafana : http://localhost:3000
- Keycloak : http://localhost:8180 (admin / admin)

## Organisation
- `docs/adr/` : décisions d'architecture 
- `docs/c4/` : diagrammes C4 en Structurizr DSL
- `docs/arc42/` : dossier d'architecture
- `docs/rapports/` : rapport des tests de charge et de résilience
- `docs/domaine/` : Event Storming, sous-domaines et carte de contexte
- `docs/securite/` : modèle de menaces STRIDE
- `docs/runbook.md` : que faire quand une alerte arrive
- `docs/post-mortem/` : post-mortems des incidents
- `docs/revue-atam.md` : revue ATAM allégée (scénarios, compromis, risques)
- `src/` : code
- `contrats/` : schémas des événements échangés par Redpanda
- `load-tests/` : scripts k6

## Règles
- Pas de push direct sur `main` : une branche, puis une pull request relue par un autre membre.
- Un ADR par décision importante.