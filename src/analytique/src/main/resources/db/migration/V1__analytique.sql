-- Schéma de l'analytique, propriété du seul service analytique (ADR 0004, ADR 0007).

-- Copie de ce qu'il faut savoir d'un spectacle (R9) : à qui il appartient, et son titre.
-- Gardée lors d'une reconstruction complète : catalogue.evenements peut ne plus contenir la VenteProgrammee.
CREATE TABLE spectacle (
    id              uuid         PRIMARY KEY,
    organisateur_id uuid         NOT NULL,
    titre           varchar(200) NOT NULL
);

CREATE INDEX spectacle_par_organisateur ON spectacle (organisateur_id);

-- Identifiants des événements déjà appliqués : écrits dans la même transaction que les agrégats (Q9).
CREATE TABLE evenement_traite (
    id         uuid        PRIMARY KEY,
    traite_le  timestamptz NOT NULL DEFAULT now()
);

-- Messages illisibles ou non conformes, gardés tels quels pour que l'écart reste visible.
CREATE TABLE evenement_rejete (
    topic       varchar(100) NOT NULL,
    partition   integer      NOT NULL,
    "offset"    bigint       NOT NULL,
    motif       varchar(200) NOT NULL,
    contenu     text         NOT NULL,
    rejete_le   timestamptz  NOT NULL DEFAULT now(),
    PRIMARY KEY (topic, partition, "offset")
);

-- Agrégats : des sommes, donc indépendantes de l'ordre de lecture.
CREATE TABLE ventes_par_categorie (
    spectacle_id     uuid        NOT NULL,
    categorie        varchar(30) NOT NULL,
    places           bigint      NOT NULL,
    montant_centimes bigint      NOT NULL,
    PRIMARY KEY (spectacle_id, categorie)
);

-- La minute est celle du fait métier (champ time), pas celle du traitement : un rejeu redonne les mêmes courbes.
CREATE TABLE ventes_par_minute (
    spectacle_id     uuid        NOT NULL,
    minute           timestamptz NOT NULL,
    places           bigint      NOT NULL,
    montant_centimes bigint      NOT NULL,
    PRIMARY KEY (spectacle_id, minute)
);
