# Analytique

Agrégats des ventes en temps réel pour le tableau de bord des organisateurs ([ADR 0007](../../docs/adr/0007-traitement-flux-analytique.md)). Créé à partir du [gabarit de service](../gabarit-service/README.md).

## Événements consommés

| Topic                     | Événement utilisé                                                                                              | Effet                                                         |
|---------------------------|----------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------|
| `catalogue.evenements`    | `VenteProgrammee` ([contrat](../../contrats/catalogue/VenteProgrammee.v1.schema.json))                         | Copie de l'organisateur et du titre dans la table `spectacle` |
| `reservation.evenements`  | `VenteConfirmee` ([contrat](../../contrats/reservation/VenteConfirmee.v1.schema.json))                         | Places et chiffre d'affaires, par catégorie et par minute     |
| `file-attente.evenements` | `AcheteurEntreDansLaFile`, `EntreeEnDoubleRamenee`, `AcheteurAdmis` ([contrats](../../contrats/file-attente/)) | Entrées, entrées en double et admissions, par minute          |

Les autres types sont ignorés (lecteur tolérant). Des événements de la file, seuls le spectacle et l'heure sont gardés : ni compte, ni rang.

## Tableau de bord

| Requête                                    | Accès                                          | Réponse                                                                                                   |
|--------------------------------------------|------------------------------------------------|-----------------------------------------------------------------------------------------------------------|
| `GET /api/analytique/spectacles`           | Rôle `organisateur`                            | Les spectacles du compte connecté : `spectacleId` et `titre`, par titre                                   |
| `GET /api/analytique/spectacles/{id}/flux` | Rôle `organisateur`, organisateur du spectacle | Flux SSE `text/event-stream` : un événement `tableau` à l'ouverture, puis à chaque changement ; 404 sinon |

Chaque événement contient le titre, les totaux (places et montant en centimes), les ventes par catégorie et par minute, et la file d'attente : entrées, entrées en double, admissions, acheteurs en attente (entrées moins admissions) et détail par minute. La file ne publie ni les abandons ni, pendant une panne de Redpanda, les événements qu'elle n'a pas pu envoyer : ses chiffres sont des minimums (ADR 0007). Chaque seconde, le service relit les agrégats des spectacles suivis et n'envoie un événement que s'ils ont changé. Le flux se ferme à l'expiration du jeton d'accès (`exp`) : le frontend le rouvre avec le jeton renouvelé. Le jeton part dans l'en-tête `Authorization`, donc le navigateur lit le flux avec `fetch` et non `EventSource` (ADR 0007, §4).

L'application web l'affiche sur `/organisateur/spectacles/{spectacleId}` ([application web](../frontend/README.md#écrans)).

```powershell
curl.exe -N -H "Authorization: Bearer $jeton" http://localhost:8080/api/analytique/spectacles/<id>/flux
```

## Traitement

- Groupe de consommateurs `analytique`, lecture par lots, première lecture depuis le début des topics.
- Un lot, une transaction PostgreSQL : les identifiants sont notés dans `evenement_traite`, et seuls les nouveaux sont appliqués. L'offset n'est validé qu'après : un événement relu après une panne n'est jamais compté deux fois (Q9).
- Un message illisible ou incomplet est rangé dans `evenement_rejete` avec son contenu brut, sans bloquer la partition.
- Si PostgreSQL est indisponible, le lot est réessayé toutes les 2 s sans avancer l'offset : rien n'est perdu.

## Métriques

| Métrique                                   | Sens                                                                                 |
|--------------------------------------------|--------------------------------------------------------------------------------------|
| `ticketrush.analytique.vente.delai`        | Secondes entre une vente (champ `time`) et sa prise en compte dans les agrégats (Q6) |
| `ticketrush.analytique.evenements.ignores` | Événements écartés, par `motif` : `deja_traite`, `non_utilise`, `rejete` (Q9)        |

## Code

| Paquet           | Contenu                                                                                               |
|------------------|-------------------------------------------------------------------------------------------------------|
| `domaine`        | Événements utiles, sommes d'un lot (`Ventes`, `MouvementsFile`), `Tableau` (Java pur)                 |
| `application`    | Cas d'utilisation `TraiterLot` et `ConsulterTableau`, ports `Projections` et `LectureTableaux`        |
| `infrastructure` | Écoute Kafka par lots, lecteur tolérant, PostgreSQL (schéma `analytique`, Flyway), sécurité, flux SSE |

## Tests

`mvn verify` lance les tests du domaine, du traitement d'un lot, du contrôle d'accès et de la diffusion, ArchUnit, et des tests d'intégration avec un vrai PostgreSQL et un vrai Redpanda (Testcontainers : Docker doit tourner).