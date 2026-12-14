# Catalogue

Spectacles et places mis en vente. Créé à partir du [gabarit de service](../gabarit-service/README.md).

## API

| Requête                              | Accès               | Réponse                                                  |
|--------------------------------------|---------------------|----------------------------------------------------------|
| `POST /api/catalogue/spectacles`     | Rôle `organisateur` | 201 et l'`id` du spectacle ; 400 si une règle est violée |
| `GET /api/catalogue/spectacles`      | Public              | Spectacles à venir, résumés par catégorie                |
| `GET /api/catalogue/spectacles?date=2026-12-20&lieu=paris&artiste=orchestre` | Public | Recherche : chaque critère est facultatif |
| `GET /api/catalogue/spectacles/{id}` | Public              | Un spectacle, ou 404                                     |

Exemple de programmation :

```json
{
  "titre": "Concert de clôture", "artiste": "Orchestre de Paris", "salle": "Accor Arena", "lieu": "Paris",
  "debut": "2026-12-20T19:00:00Z", "ouvertureVente": "2026-11-24T18:00:00Z", "devise": "EUR",
  "categories": [ { "nom": "fosse", "prixCentimes": 4500, "nombrePlaces": 3000 },
                  { "nom": "assise", "prixCentimes": 6500, "nombrePlaces": 2000 } ]
}
```

`artiste` et `salle` sont facultatifs ; `lieu` est la ville. Le plan de salle, ce sont les catégories : nom, prix et nombre de places.

Règles : l'ouverture de la vente est dans le futur et avant le début du spectacle, 5 000 places au plus, noms de catégorie en minuscules et sans doublon.

## Recherche

- `date` : le jour du spectacle, à l'heure de Paris (format `AAAA-MM-JJ`).
- `lieu` : une partie de la ville ou de la salle ; `artiste` : une partie du nom de l'artiste.
- Majuscules et accents ne comptent pas (« zenith » trouve « Zénith »).

La recherche filtre la liste des spectacles à venir déjà en cache : elle ne lit pas PostgreSQL de plus au pic (Q14).

## Modèles d'écriture et de lecture (CQRS)

- **Écriture** : l'agrégat `Spectacle`, tables `spectacle` et `place` (toutes les places, reprises par la réservation).
- **Lecture** : table `spectacle_lecture`, une ligne par spectacle et ses catégories résumées en JSON. Toutes les consultations et la recherche la lisent.
- **Projection** : `ProjectionCatalogue` transforme `VenteProgrammee` en ligne de lecture, dans la même transaction que l'écriture.

Détail et alternatives : [ADR 0011](../../docs/adr/0011-cache-catalogue.md).

## Cache

La liste des spectacles à venir et la fiche d'un spectacle sont mises en cache dans Redis pendant 5 s ([ADR 0011](../../docs/adr/0011-cache-catalogue.md), Q14). Programmer un spectacle vide la liste en cache. Si Redis est en panne, le catalogue lit directement le modèle de lecture.

## Événement publié

À chaque programmation, `VenteProgrammee` est publié sur `catalogue.evenements` ([contrat](../../contrats/catalogue/VenteProgrammee.v1.schema.json)), par une boîte d'envoi ([ADR 0009](../../docs/adr/0009-boite-envoi-catalogue.md)).

## Code

| Paquet           | Contenu                                                                                                        |
|------------------|----------------------------------------------------------------------------------------------------------------|
| `domaine`        | Agrégat `Spectacle` et ses règles, événement `VenteProgrammee` (Java pur)                                      |
| `application`    | Cas d'utilisation `ProgrammerSpectacle`, `ConsulterCatalogue` et `RechercherSpectacles`, projection, ports     |
| `infrastructure` | API web, sécurité, PostgreSQL (schéma `catalogue`, Flyway), cache Redis, boîte d'envoi et relais vers Redpanda |

## Tests

`mvn verify` lance les tests du domaine, ArchUnit, et des tests d'intégration avec un vrai PostgreSQL, un vrai Redis et un vrai Redpanda, ainsi qu'un test avec Redis en panne (Testcontainers : Docker doit tourner).
