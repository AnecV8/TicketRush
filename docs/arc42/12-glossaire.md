# 12. Glossaire

| Terme | Définition | Contexte délimité |
|---|---|---|
| Acheteur | Personne qui cherche un spectacle, rejoint la file d'attente et achète une place. Identifiée par son compte Keycloak | Tous |
| Admission | Sortie d'un acheteur de la file d'attente : il reçoit un jeton d'admission et peut réserver | File d'attente |
| Débit d'admission | Nombre maximal d'acheteurs admis par seconde, fixé selon la capacité mesurée de la réservation | File d'attente |
| Entrée en double | Nouvelle tentative du même compte pour rejoindre la même file : elle renvoie la position existante | File d'attente |
| Événement (de domaine) | Fait passé publié sur Redpanda, par exemple `VenteConfirmee`. À ne pas confondre avec le spectacle, qu'on appelle aussi « événement » dans le langage courant | Tous |
| File d'attente virtuelle | File, propre à une vente, où les acheteurs attendent leur tour d'accéder à la réservation | File d'attente |
| Jeton d'accès | Jeton OIDC signé par Keycloak, qui prouve l'identité de l'utilisateur et ses rôles | Identité |
| Jeton d'admission | Jeton signé par la file d'attente, valable peu de temps, lié à un compte et à une vente : il autorise à réserver | File d'attente, Réservation |
| Ouverture de la vente | Heure, fixée par l'organisateur, à partir de laquelle les acheteurs sont admis | Catalogue, File d'attente |
| Place | Siège ou emplacement d'une salle pour un spectacle donné, avec une catégorie et un prix | Catalogue, Réservation |
| Plan de salle | Disposition des places d'une salle, groupées par catégorie | Catalogue |
| Position | Rang d'un acheteur dans la file d'attente | File d'attente |
| Salle | Lieu où se déroule un spectacle, avec sa capacité | Catalogue |
| Salle d'attente | Partie de la file où attendent les acheteurs arrivés avant l'ouverture | File d'attente |
| Spectacle | Concert ou événement sportif mis en vente, à une date et dans une salle. Mot préféré à « événement » pour éviter la confusion avec les événements de domaine | Catalogue |
| Temps d'attente estimé | Durée calculée à partir de la position et du débit d'admission | File d'attente |
# 12. Glossaire

| Terme | Définition | Contexte délimité |
|---|---|---|
| Acheteur | Personne qui cherche un spectacle, rejoint la file d'attente et achète une place. Identifiée par son compte Keycloak | Tous |
| Admission | Sortie d'un acheteur de la file d'attente : il reçoit un jeton d'admission et peut réserver | File d'attente |
| Billet | Titre d'accès émis pour une place vendue, après un paiement accepté. Une place n'a jamais plus d'un billet | Réservation |
| Blocage | Réservation temporaire de 1 à 4 places pour un acheteur admis, le temps qu'il paie (5 min). Une place bloquée n'est plus proposée aux autres | Réservation |
| Boîte d'envoi | Table où un service écrit ses événements dans la même transaction que ses données, avant qu'un relais les publie sur Redpanda (*outbox*) | Catalogue, Réservation |
| Clé d'idempotence | Identifiant qui rend une requête rejouable sans effet en double : la même réservation n'est ni créée ni débitée deux fois | Réservation |
| Compensation | Action qui annule l'effet d'une étape déjà faite quand une étape suivante échoue : un paiement refusé libère les places bloquées | Réservation |
| Débit d'admission | Nombre maximal d'acheteurs admis par seconde, fixé selon la capacité mesurée de la réservation | File d'attente |
| Disjoncteur | Protection qui cesse d'appeler le prestataire de paiement après plusieurs échecs, puis réessaie après une pause (*circuit breaker*) | Réservation |
| Entrée en double | Nouvelle tentative du même compte pour rejoindre la même file : elle renvoie la position existante | File d'attente |
| Événement (de domaine) | Fait passé publié sur Redpanda, par exemple `VenteConfirmee`. À ne pas confondre avec le spectacle, qu'on appelle aussi « événement » dans le langage courant | Tous |
| Expiration | Fin d'un blocage non payé à temps : les places reviennent en vente | Réservation |
| File d'attente virtuelle | File, propre à une vente, où les acheteurs attendent leur tour d'accéder à la réservation | File d'attente |
| Jeton d'accès | Jeton OIDC signé par Keycloak, qui prouve l'identité de l'utilisateur et ses rôles | Identité |
| Jeton d'admission | Jeton signé par la file d'attente, valable peu de temps, lié à un compte et à une vente : il autorise à réserver | File d'attente, Réservation |
| Ouverture de la vente | Heure, fixée par l'organisateur, à partir de laquelle les acheteurs sont admis | Catalogue, File d'attente |
| Place | Siège ou emplacement d'une salle pour un spectacle donné, avec une catégorie et un prix | Catalogue, Réservation |
| Plan de salle | Disposition des places d'une salle, groupées par catégorie | Catalogue |
| Position | Rang d'un acheteur dans la file d'attente | File d'attente |
| Prestataire de paiement | Système externe qui débite l'acheteur, simulé et volontairement instable dans le projet | Réservation |
| Réservation | Ensemble des places bloquées par un acheteur et leur parcours jusqu'au paiement : bloquée, paiement en cours, puis confirmée, annulée ou expirée | Réservation |
| Saga de paiement | Enchaînement bloquer, débiter, confirmer, conduit par la réservation, où chaque échec a sa compensation | Réservation |
| Salle | Lieu où se déroule un spectacle, avec sa capacité | Catalogue |
| Salle d'attente | Partie de la file où attendent les acheteurs arrivés avant l'ouverture | File d'attente |
| Spectacle | Concert ou événement sportif mis en vente, à une date et dans une salle. Mot préféré à « événement » pour éviter la confusion avec les événements de domaine | Catalogue |
| Stock | Ensemble des places d'une vente avec leur état (libre, bloquée, vendue), tenu par la réservation à partir de `VenteProgrammee` | Réservation |
| Survente | Vente d'une même place à deux acheteurs : ce que TicketRush garantit de ne jamais faire (Q1) | Réservation |
| Temps d'attente estimé | Durée calculée à partir de la position et du débit d'admission | File d'attente |
