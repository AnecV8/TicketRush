# Passerelle d'API

Seule porte d'entrée de TicketRush ([ADR 0004](../../docs/adr/0004-decoupage-services.md)). Elle vérifie le jeton d'accès de chaque requête, puis la transmet au service concerné ([ADR 0006](../../docs/adr/0006-securite-oidc-jetons-signes.md)). Construite à partir du [gabarit de service](../gabarit-service/README.md), avec Spring Cloud Gateway ([ADR 0008](../../docs/adr/0008-technologie-passerelle.md)).

## Routes

| Chemin                  | Service        | Jeton d'accès exigé          |
|-------------------------|----------------|------------------------------|
| `GET /api/catalogue/**` | Catalogue      | Non (lecture publique, Q14)  |
| `/api/catalogue/**`     | Catalogue      | Oui (création de spectacles) |
| `/api/file-attente/**`  | File d'attente | Oui                          |
| `/api/reservations/**`  | Réservation    | Oui                          |
| `/api/analytique/**`    | Analytique     | Oui                          |

L'adresse de chaque service se change par variable d'environnement (`TICKETRUSH_CATALOGUE_URL`, `TICKETRUSH_FILE_ATTENTE_URL`, `TICKETRUSH_RESERVATION_URL`, `TICKETRUSH_ANALYTIQUE_URL`).

## Ce que vérifie la passerelle

| Cas                                                                     | Réponse                                                         | Le service est-il appelé ?                     |
|-------------------------------------------------------------------------|-----------------------------------------------------------------|------------------------------------------------|
| Pas de jeton, jeton expiré, mal signé, autre émetteur ou autre audience | 401                                                             | Non (Q5)                                       |
| Jeton valide                                                            | Réponse du service, jeton retransmis                            | Oui, et il revérifie le jeton (zéro confiance) |
| Service arrêté ou injoignable                                           | 502, au format Problem Details (RFC 9457), sans adresse interne | —                                              |

Chaque refus est journalisé avec son motif (`absent`, `expire`, `signature`, `audience`, `autre`), jamais avec le jeton, et compté dans la métrique `ticketrush.securite.refus` (Q13).

## Jeton d'admission

Une demande de réservation (toute requête non-GET sur `/api/reservations/**`) doit aussi porter l'en-tête `Jeton-Admission`, reçu de la file d'attente ([ADR 0010](../../docs/adr/0010-file-attente.md)). La passerelle le vérifie avec la **clé publique** de la file seulement ([ADR 0006](../../docs/adr/0006-securite-oidc-jetons-signes.md)) :

| Cas                                                                       | Réponse                                        | Réservation appelée ?               |
|---------------------------------------------------------------------------|------------------------------------------------|-------------------------------------|
| Jeton d'admission absent, expiré, mal signé, ou émis pour un autre compte | 403, au format Problem Details                 | Non (Q12, Q13)                      |
| Jeton d'admission valide                                                  | Réponse du service, les deux jetons retransmis | Oui, et elle vérifie aussi la vente |

Les refus sont comptés dans `ticketrush.securite.refus` avec un motif `admission_…` (`admission_absente`, `admission_expiree`, `admission_autre_compte`…). La clé publique est donnée par `TICKETRUSH_CLE_ADMISSION_PUBLIQUE` ; par défaut, c'est la clé de test du dépôt.

## Lancer la passerelle

```powershell
mvn verify
docker compose up -d --build --wait passerelle
```

Si le port 8080 est déjà pris sur le poste, choisir un autre port hôte :

```powershell
$env:TICKETRUSH_PASSERELLE_PORT = "8090"
docker compose up -d --build --wait passerelle
```

## Essayer avec un vrai jeton

Le client Keycloak `ticketrush-tests` permet d'obtenir un jeton sans navigateur (réservé aux essais, dette D12) :

```powershell
$jeton = (Invoke-RestMethod -Method Post -Uri http://localhost:8180/realms/ticketrush/protocol/openid-connect/token `
  -Body @{ grant_type = "password"; client_id = "ticketrush-tests"; username = "acheteur1"; password = "acheteur1" }).access_token

curl.exe -i -X POST http://localhost:8080/api/reservations                                   # 401
curl.exe -i -X POST http://localhost:8080/api/reservations -H "Authorization: Bearer $jeton"  # transmis au service
```

Comptes de test du realm : `acheteur1` / `acheteur1` (rôle `acheteur`), `organisateur1` / `organisateur1` (rôle `organisateur`).

## Tests

| Test               | Vérifie                                                                                                                 |
|--------------------|-------------------------------------------------------------------------------------------------------------------------|
| `ScenarioQ5Test`   | Les 401 du tableau ci-dessus, sans appel au service ; jeton valide transmis ; catalogue public ; service en panne → 502 |
| `ArchitectureTest` | Sens des dépendances entre `domaine`, `application` et `infrastructure` (Q10)                                           |

`ScenarioQ5Test` remplace Keycloak et les services par un faux serveur HTTP local : il tourne en CI sans aucun conteneur.
