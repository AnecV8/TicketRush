# File d'attente

Salle d'attente virtuelle des ventes ([ADR 0010](../../docs/adr/0010-file-attente.md)) : elle range les acheteurs, les admet à débit fixe et leur remet un jeton d'admission signé ([ADR 0006](../../docs/adr/0006-securite-oidc-jetons-signes.md)). Créée à partir du [gabarit de service](../gabarit-service/README.md).

## API (rôle `acheteur`)

| Requête                                               | Réponse                                                           |
|-------------------------------------------------------|-------------------------------------------------------------------|
| `POST /api/file-attente/ventes/{spectacleId}/entree`  | Sa place : étape, position, attente estimée, ou jeton d'admission |
| `GET /api/file-attente/ventes/{spectacleId}/position` | Idem, ou 404 si l'acheteur n'est pas entré                        |

Erreurs : 404 si la vente est inconnue, 409 si la salle d'attente n'est pas encore ouverte.

## Règles

| Moment                            | Règle                                                                  |
|-----------------------------------|------------------------------------------------------------------------|
| Plus de 15 min avant l'ouverture  | Entrée refusée (409)                                                   |
| Dans les 15 min avant l'ouverture | Salle d'attente : tirage au sort à l'ouverture, pas encore de position |
| Après l'ouverture                 | Ordre d'arrivée (Q12)                                                  |
| Tout est vendu                    | File fermée (étape `FERMEE`) : plus d'entrée ni d'admission            |
| Toujours                          | Un compte = une position, même s'il entre plusieurs fois (Q13)         |

Chaque seconde, les N premiers de chaque vente ouverte sont admis (`TICKETRUSH_DEBIT_ADMISSION`, 50 par défaut). Un acheteur admis reçoit un jeton d'admission ES256 valable 10 minutes, qui contient son compte (`sub`), la vente (`vente`) et un identifiant unique (`jti`). La clé publique de vérification est [`admission-test.public.jwk.json`](src/main/resources/admission-test.public.jwk.json) ; la paire de clés est une clé de test (dette D16).

## Événements

La file lit `VenteProgrammee` sur `catalogue.evenements` pour connaître les ventes et leur heure d'ouverture (relation R2 de la [carte de contexte](../../docs/domaine/carte-de-contexte.md)), et `StockEpuise` sur `reservation.evenements` pour fermer la file quand la dernière place est vendue (R4).

Elle publie sur `file-attente.evenements` (clé = `spectacleId`, R6), selon les [contrats](../../contrats/file-attente/) :

| Événement                 | Quand                                                                                |
|---------------------------|--------------------------------------------------------------------------------------|
| `AcheteurEntreDansLaFile` | Un compte entre pour la première fois (avec son rang)                                |
| `EntreeEnDoubleRamenee`   | Un compte déjà dans la file redemande à entrer                                       |
| `AcheteurAdmis`           | Un acheteur reçoit son jeton d'admission (avec son rang ; le jeton n'est pas publié) |

Envoi direct, sans boîte d'envoi : si Redpanda est indisponible, l'événement est perdu, mais l'acheteur garde sa place ([ADR 0010](../../docs/adr/0010-file-attente.md)).

## Tests

`mvn verify` lance les tests du domaine, ArchUnit, et des tests d'intégration avec un vrai Redis et un vrai Redpanda (Testcontainers : Docker doit tourner).
