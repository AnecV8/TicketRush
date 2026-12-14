workspace "TicketRush" {
  model {
    acheteur = person "Acheteur" "Achète des billets lors des mises en vente"
    organisateur = person "Organisateur" "Suit ses ventes en temps réel"
    ticketrush = softwareSystem "TicketRush" "Billetterie à forte affluence" {
      frontend = container "Application web" "Parcours acheteur et tableau de bord de l'organisateur" "React, Vite, servie par nginx" "Navigateur"
      passerelle = container "Passerelle d'API" "Seul point d'entrée HTTP : vérifie le jeton d'accès et le jeton d'admission, puis route vers les services (ADR 0006)" "Java, Spring Boot"
      catalogue = container "Catalogue" "Spectacles, salles et places, lectures mises en cache (ADR 0011)" "Java, Spring Boot"
      fileAttente = container "File d'attente" "Donne une position à chaque acheteur, l'admet au débit fixé et signe son jeton d'admission" "Java, Spring Boot" {
        # Architecture hexagonale (ADR 0005) : domaine et cas d'utilisation au centre, adaptateurs autour (ADR 0010).
        apiFile = component "API de la file" "Entrer dans la file, consulter sa position" "Spring MVC (FileAttenteControleur)"
        securiteFile = component "Sécurité" "Revérifie le jeton d'accès, exige le rôle acheteur (ADR 0006)" "Spring Security"
        entrer = component "Entrer dans la file" "Une position par compte (Q13), tirage au sort en salle d'attente (H1)" "Cas d'utilisation"
        admettre = component "Admettre les suivants" "Admet les N premiers de chaque vente ouverte (H2), un tour à la fois" "Cas d'utilisation"
        ouvrir = component "Ouvrir la file" "Enregistre une vente programmée et son heure d'ouverture" "Cas d'utilisation"
        vente = component "Vente" "Étapes de la vente, rang, attente estimée" "Domaine, Java pur"
        tacheAdmission = component "Tâche d'admission" "Lance un tour d'admission chaque seconde" "Spring @Scheduled"
        filesRedis = component "Files Redis" "Files triées par vente, jetons d'admission, verrou du tour" "Spring Data Redis"
        signature = component "Signature du jeton" "Signe le jeton d'admission avec la clé privée de la file" "Nimbus JOSE, ES256"
        ecouteCatalogue = component "Écoute du catalogue" "Lit VenteProgrammee, écarte les messages illisibles" "Spring Kafka"
        publication = component "Publication des événements" "Publie entrées, doublons et admissions, sur un fil séparé" "Spring Kafka"
      }
      reservation = container "Réservation et paiement" "Bloque les places dans PostgreSQL (ADR 0013), conduit la saga de paiement et émet les billets (ADR 0014)" "Java, Spring Boot" {
        # Architecture hexagonale (ADR 0005) : domaine et cas d'utilisation au centre, adaptateurs autour (ADR 0013, ADR 0014).
        apiReservation = component "API de réservation" "Plan de salle, réserver, payer, consulter une réservation" "Spring MVC (ReservationControleur)"
        securiteReservation = component "Sécurité de la réservation" "Revérifie le jeton d'accès (rôle acheteur) et le jeton d'admission, dont la vente (ADR 0006)" "Spring Security, Nimbus JOSE"
        reserver = component "Réserver des places" "1 à 4 places, tout ou rien, clé d'idempotence" "Cas d'utilisation"
        payer = component "Payer la réservation" "Orchestre la saga : deux transactions, appel au prestataire hors transaction" "Cas d'utilisation"
        expirer = component "Expirer les réservations" "Remet en vente les places non payées après 5 min" "Cas d'utilisation"
        ouvrirVente = component "Ouvrir la vente" "Crée le stock à partir de VenteProgrammee" "Cas d'utilisation"
        agregatReservation = component "Réservation" "Agrégat et machine à états de la saga" "Domaine, Java pur"
        stock = component "Stock de places" "Blocage par mise à jour conditionnelle, billets (ADR 0013)" "Spring JDBC (StockJdbc)"
        reservationsJdbc = component "Réservations enregistrées" "Verrou optimiste par la colonne version" "Spring JDBC"
        tacheExpiration = component "Tâche d'expiration" "Lance un passage d'expiration toutes les 5 s" "Spring @Scheduled"
        clientPaiement = component "Client du prestataire" "Couche anticorruption : délais de 500 ms et 2 s, disjoncteur, clé d'idempotence" "RestClient"
        boiteEnvoiReservation = component "Boîte d'envoi et relais" "VenteConfirmee et StockEpuise, publiés toutes les 500 ms" "Spring JDBC, Spring Kafka"
        ecouteCatalogueReservation = component "Écoute du catalogue (réservation)" "Lit VenteProgrammee, sans effet en double" "Spring Kafka"
      }
      analytique = container "Analytique temps réel" "Agrège les ventes et la file d'attente, pousse le tableau de bord en SSE (ADR 0007)" "Java, Spring Boot"
      postgres = container "PostgreSQL" "Un schéma par service" "PostgreSQL 16" "Base"
      redis = container "Redis" "File d'attente et cache du catalogue" "Redis 7" "Base"
      redpanda = container "Redpanda" "Bus d'événements, un topic par contexte (ADR 0001)" "Protocole Kafka" "Bus"
      keycloak = container "Keycloak" "Fournisseur d'identité" "Keycloak 26, OIDC" "Plateforme"
      observabilite = container "observabilite" "Traces, métriques et journaux (ADR 0002)" "grafana/otel-lgtm" "Plateforme"
    }
    paiement = softwareSystem "Prestataire de paiement" "Simulé et instable (src/paiement-simule)" "External"

    acheteur -> ticketrush "Rejoint la file, réserve, paie" "HTTPS"
    organisateur -> ticketrush "Consulte le tableau de bord" "HTTPS"
    ticketrush -> paiement "Débite le client" "HTTPS"

    acheteur -> frontend "Rejoint la file, réserve, paie" "HTTPS"
    organisateur -> frontend "Consulte le tableau de bord" "HTTPS"
    frontend -> keycloak "Connecte l'utilisateur" "OIDC"
    frontend -> passerelle "Appelle l'API avec le jeton, par sa propre origine (ADR 0012)" "HTTPS, JSON"
    passerelle -> keycloak "Récupère les clés de vérification des jetons" "HTTPS"
    catalogue -> keycloak "Récupère les clés de vérification des jetons" "HTTPS"
    fileAttente -> keycloak "Récupère les clés de vérification des jetons" "HTTPS"
    reservation -> keycloak "Récupère les clés de vérification des jetons" "HTTPS"
    analytique -> keycloak "Récupère les clés de vérification des jetons" "HTTPS"
    passerelle -> catalogue "Route" "HTTP"
    passerelle -> fileAttente "Route" "HTTP"
    passerelle -> reservation "Route" "HTTP"
    passerelle -> analytique "Route, dont le flux SSE du tableau de bord" "HTTP, SSE"

    catalogue -> postgres "Lit et écrit" "JDBC"
    catalogue -> redis "Met en cache ses lectures" "RESP"
    fileAttente -> redis "Lit et écrit" "RESP"
    reservation -> postgres "Lit et écrit, outbox" "JDBC"
    analytique -> postgres "Lit et écrit ses agrégats" "JDBC"
    reservation -> paiement "Débite le client, clé d'idempotence, délai de 2 s et disjoncteur" "HTTPS"

    catalogue -> redpanda "Publie catalogue.evenements" "Kafka" "Evenement"
    reservation -> redpanda "Publie reservation.evenements, consomme catalogue.evenements" "Kafka" "Evenement"
    analytique -> redpanda "Consomme reservation.evenements, file-attente.evenements et catalogue.evenements (organisateur de chaque spectacle)" "Kafka" "Evenement"
    fileAttente -> redpanda "Publie file-attente.evenements, consomme catalogue.evenements (ouverture des ventes) et reservation.evenements (stock épuisé)" "Kafka" "Evenement"

    passerelle -> observabilite "Envoie sa télémétrie" "OTLP" "Telemetrie"
    catalogue -> observabilite "Envoie sa télémétrie" "OTLP" "Telemetrie"
    fileAttente -> observabilite "Envoie sa télémétrie" "OTLP" "Telemetrie"
    reservation -> observabilite "Envoie sa télémétrie" "OTLP" "Telemetrie"
    analytique -> observabilite "Envoie sa télémétrie" "OTLP" "Telemetrie"

    passerelle -> securiteFile "Route /api/file-attente/** avec le jeton d'accès" "HTTP"
    securiteFile -> apiFile "Laisse passer les acheteurs au jeton valide"
    securiteFile -> keycloak "Récupère les clés de vérification des jetons" "HTTPS"
    apiFile -> entrer "Appelle"
    entrer -> vente "Calcule l'étape et le rang"
    entrer -> filesRedis "Ajoute le compte, lit sa position"
    entrer -> publication "Annonce l'entrée ou le doublon"
    tacheAdmission -> admettre "Lance un tour"
    admettre -> filesRedis "Prend le verrou, retire les premiers, garde leur jeton"
    admettre -> signature "Fait signer le jeton d'admission"
    admettre -> publication "Annonce l'admission"
    ecouteCatalogue -> ouvrir "Transmet la vente"
    ouvrir -> filesRedis "Enregistre la vente"
    filesRedis -> redis "Lit et écrit" "RESP"
    ecouteCatalogue -> redpanda "Consomme catalogue.evenements" "Kafka" "Evenement"
    publication -> redpanda "Publie file-attente.evenements" "Kafka" "Evenement"

    passerelle -> securiteReservation "Route /api/reservations/** avec le jeton d'accès et le jeton d'admission" "HTTP"
    securiteReservation -> apiReservation "Laisse passer les acheteurs admis"
    securiteReservation -> keycloak "Récupère les clés de vérification des jetons" "HTTPS"
    apiReservation -> reserver "Appelle"
    apiReservation -> payer "Appelle"
    reserver -> stock "Bloque les places demandées, si elles sont libres"
    reserver -> agregatReservation "Crée la réservation"
    reserver -> reservationsJdbc "Enregistre la réservation"
    payer -> agregatReservation "Fait avancer la machine à états"
    payer -> clientPaiement "Débite l'acheteur"
    payer -> stock "Vend les places ou les libère"
    payer -> boiteEnvoiReservation "Dépose VenteConfirmee et StockEpuise"
    tacheExpiration -> expirer "Lance un passage"
    expirer -> reservationsJdbc "Expire, avec le verrou optimiste"
    expirer -> stock "Libère les places"
    ecouteCatalogueReservation -> ouvrirVente "Transmet la vente"
    ouvrirVente -> stock "Crée les places"
    stock -> postgres "Lit et écrit" "JDBC"
    reservationsJdbc -> postgres "Lit et écrit" "JDBC"
    boiteEnvoiReservation -> postgres "Écrit et relit la boîte d'envoi" "JDBC"
    boiteEnvoiReservation -> redpanda "Publie reservation.evenements" "Kafka" "Evenement"
    ecouteCatalogueReservation -> redpanda "Consomme catalogue.evenements" "Kafka" "Evenement"
    clientPaiement -> paiement "Débite le client" "HTTPS"
  }
  views {
    systemContext ticketrush "Contexte" {
      include *
      autolayout lr
    }
    container ticketrush "Conteneurs" {
      include *
      autolayout lr
    }
    component fileAttente "Composants-file-attente" {
      include *
      autolayout lr
    }
    component reservation "Composants-reservation" {
      include *
      autolayout lr
    }
    styles {
      element "External" {
        background #999999
      }
      element "Navigateur" {
        shape WebBrowser
      }
      element "Base" {
        shape Cylinder
      }
      element "Bus" {
        shape Pipe
      }
      relationship "Relationship" {
        dashed false
      }
      relationship "Evenement" {
        dashed true
      }
      relationship "Telemetrie" {
        dashed true
        color #999999
      }
    }
  }
  configuration {
    scope softwaresystem
  }
}