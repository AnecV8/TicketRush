# Réservation et paiement

Stock de places, saga de paiement et émission des billets. Créé à partir du [gabarit de service](../gabarit-service/README.md). Cœur du zéro survente ([ADR 0013](../../docs/adr/0013-coherence-stock.md)) et de la saga ([ADR 0014](../../docs/adr/0014-saga-paiement.md)).

## API

Toutes les requêtes demandent un jeton d'accès. Les deux `POST` demandent le rôle `acheteur` et l'en-tête `Jeton-Admission`, revérifié ici après la passerelle ([ADR 0006](../../docs/adr/0006-securite-oidc-jetons-signes.md), §3).

| Requête                                         | Réponse                                                                                           |
|-------------------------------------------------|---------------------------------------------------------------------------------------------------|
| `GET /api/reservations/ventes/{id}/places`      | Plan de salle : chaque place, libre ou non ; 404 si la vente est inconnue                         |
| `POST /api/reservations`                        | 201 : places bloquées 5 min ; 409 : une place est déjà prise (rien n'est bloqué) ; 403 : jeton d'admission invalide ou d'une autre vente |
| `POST /api/reservations/{id}/paiement`          | 200 : confirmée, billets émis ; 402 : paiement refusé, places libérées ; 503 : prestataire indisponible, réessayer avant l'expiration |
| `GET /api/reservations/{id}`                    | Une réservation du compte connecté, ou 404                                                         |

Exemple : `POST /api/reservations` avec `{ "spectacleId": "…", "placeIds": ["…", "…"] }`, 1 à 4 places. L'en-tête facultatif `Idempotency-Key` rend la requête rejouable sans réserver deux fois.

## Événements

| Topic                   | Sens     | Événement                                                                                       |
|-------------------------|----------|-------------------------------------------------------------------------------------------------|
| `catalogue.evenements`  | consommé | `VenteProgrammee` : crée le stock de la vente (idempotent)                                      |
| `reservation.evenements`| publié   | [`VenteConfirmee`](../../contrats/reservation/VenteConfirmee.v1.schema.json), clé `reservationId` |
| `reservation.evenements`| publié   | [`StockEpuise`](../../contrats/reservation/StockEpuise.v1.schema.json), une fois par vente, clé `spectacleId` |

Publication par une boîte d'envoi, comme le catalogue ([ADR 0009](../../docs/adr/0009-boite-envoi-catalogue.md)).

## Prestataire de paiement simulé

[`src/paiement-simule`](../paiement-simule/PaiementSimule.java) : un seul fichier Java, réglé par `TICKETRUSH_TAUX_REFUS` (10 % par défaut), `TICKETRUSH_TAUX_PANNE` (0 %) et `TICKETRUSH_LATENCE_PAIEMENT_MS` (100 ms). Pour Q3 : `docker compose stop paiement-simule` pendant une vente, puis `start`.

## Code

| Paquet                       | Contenu                                                                                         |
|------------------------------|-------------------------------------------------------------------------------------------------|
| `domaine`                    | Agrégat `Reservation` et sa machine à états, `PlaceReservee`, événements (Java pur)             |
| `application`                | Cas d'utilisation `ReserverPlaces`, `PayerReservation` (saga), `ExpirerReservations`, `OuvrirVente`, ports |
| `infrastructure.persistance` | `StockJdbc` (la requête de blocage) et `ReservationsJdbc` (verrou optimiste), schéma Flyway     |
| `infrastructure.evenements`  | Écoute du catalogue, boîte d'envoi et relais vers Redpanda                                      |
| `infrastructure.paiement`    | Client HTTP du prestataire (couche anticorruption), délais et disjoncteur                       |
| `infrastructure.securite`    | Jeton d'accès (Keycloak) et jeton d'admission (clé publique de la file)                         |

## Lancer

```powershell
mvn verify
docker compose up -d --build --wait reservation
```
