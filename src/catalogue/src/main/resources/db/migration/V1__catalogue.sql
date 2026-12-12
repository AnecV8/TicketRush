-- Schéma du catalogue, propriété du seul service catalogue (ADR 0004).

CREATE TABLE spectacle (
    id              uuid         PRIMARY KEY,
    organisateur_id uuid         NOT NULL,
    titre           varchar(200) NOT NULL,
    lieu            varchar(200) NOT NULL,
    debut           timestamptz  NOT NULL,
    ouverture_vente timestamptz  NOT NULL,
    devise          char(3)      NOT NULL,
    CHECK (debut > ouverture_vente)
);

CREATE INDEX spectacle_a_venir ON spectacle (debut);

CREATE TABLE place (
    place_id      uuid        PRIMARY KEY,
    spectacle_id  uuid        NOT NULL REFERENCES spectacle (id),
    libelle       varchar(40) NOT NULL,
    categorie     varchar(30) NOT NULL,
    prix_centimes bigint      NOT NULL CHECK (prix_centimes >= 0)
);

CREATE INDEX place_par_spectacle ON place (spectacle_id, categorie);

-- Boîte d'envoi (outbox, ADR 0009) : écrite dans la même transaction que le spectacle, vidée par le relais.
CREATE TABLE boite_envoi (
    id          uuid        PRIMARY KEY,
    cle         varchar(64) NOT NULL,
    type        varchar(60) NOT NULL,
    contenu     text        NOT NULL,
    -- Contexte de trace W3C de la requête d'origine (section 8) : la trace continue jusqu'aux consommateurs.
    traceparent varchar(55),
    cree_le     timestamptz NOT NULL DEFAULT now(),
    publie_le   timestamptz
);

CREATE INDEX boite_envoi_a_publier ON boite_envoi (cree_le) WHERE publie_le IS NULL;
