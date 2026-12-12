# Catalogue

Spectacles et places mis en vente. Créé à partir du [gabarit de service](../gabarit-service/README.md).

## API

| Requête                              | Accès               | Réponse                                                  |
|--------------------------------------|---------------------|----------------------------------------------------------|
| `POST /api/catalogue/spectacles`     | Rôle `organisateur` | 201 et l'`id` du spectacle ; 400 si une règle est violée |
| `GET /api/catalogue/spectacles`      | Public              | Spectacles à venir, résumés par catégorie                |
| `GET /api/catalogue/spectacles/{id}` | Public              | Un spectacle, ou 404                                     |

Exemple de programmation :

```json
{
  "titre": "Concert de clôture", "lieu": "Arena Paris",
  "debut": "2026-12-20T19:00:00Z", "ouvertureVente": "2026-11-24T18:00:00Z", "devise": "EUR",
  "categories": [ { "nom": "fosse", "prixCentimes": 4500, "nombrePlaces": 3000 },
                  { "nom": "assise", "prixCentimes": 6500, "nombrePlaces": 2000 } ]
}
```

Règles : l'ouverture de la vente est dans le futur et avant le début du spectacle, 5 000 places au plus, noms de catégorie en minuscules et sans doublon.

## Événement publié

À chaque programmation, `VenteProgrammee` est publié sur `catalogue.evenements` ([contrat](../../contrats/catalogue/VenteProgrammee.v1.schema.json)), par une boîte d'envoi ([ADR 0009](../../docs/adr/0009-boite-envoi-catalogue.md)).

## Code

| Paquet           | Contenu                                                                                           |
|------------------|---------------------------------------------------------------------------------------------------|
| `domaine`        | Agrégat `Spectacle` et ses règles, événement `VenteProgrammee` (Java pur)                         |
| `application`    | Cas d'utilisation `ProgrammerSpectacle` et `ConsulterCatalogue`, ports                            |
| `infrastructure` | API web, sécurité, PostgreSQL (schéma `catalogue`, Flyway), boîte d'envoi et relais vers Redpanda |

## Tests

`mvn verify` lance les tests du domaine, ArchUnit, et des tests d'intégration avec un vrai PostgreSQL et un vrai Redpanda (Testcontainers : Docker doit tourner).
