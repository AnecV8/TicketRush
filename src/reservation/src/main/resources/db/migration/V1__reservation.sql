-- Schéma de la réservation, propriété du seul service reservation (ADR 0004).
-- Le stock de places est la seule source de vérité de la vente (ADR 0013) : pas de copie dans Redis.

-- Une vente par spectacle, créée à la réception de VenteProgrammee (catalogue.evenements).
CREATE TABLE vente (
    spectacle_id uuid        PRIMARY KEY,
    devise       char(3)     NOT NULL,
    -- Rempli une seule fois, quand la dernière place est vendue : StockEpuise n'est publié qu'une fois.
    epuisee_le   timestamptz
);

-- Le stock : une ligne par place. Son statut ne change que par des UPDATE conditionnels (ADR 0013).
CREATE TABLE place (
    place_id       uuid        PRIMARY KEY,
    spectacle_id   uuid        NOT NULL REFERENCES vente (spectacle_id),
    categorie      varchar(30) NOT NULL,
    prix_centimes  bigint      NOT NULL CHECK (prix_centimes >= 0),
    statut         varchar(10) NOT NULL DEFAULT 'LIBRE' CHECK (statut IN ('LIBRE', 'BLOQUEE', 'VENDUE')),
    reservation_id uuid,
    -- Une place libre n'appartient à personne ; une place bloquée ou vendue appartient à une réservation.
    CHECK ((statut = 'LIBRE') = (reservation_id IS NULL))
);

CREATE INDEX place_par_vente ON place (spectacle_id, statut);
CREATE INDEX place_par_reservation ON place (reservation_id);

-- La réservation et sa machine à états (ADR 0014) : BLOQUEE → PAIEMENT_EN_COURS → CONFIRMEE, ou ANNULEE / EXPIREE.
CREATE TABLE reservation (
    id                     uuid         PRIMARY KEY,
    compte                 varchar(64)  NOT NULL,
    spectacle_id           uuid         NOT NULL REFERENCES vente (spectacle_id),
    statut                 varchar(20)  NOT NULL,
    devise                 char(3)      NOT NULL,
    montant_total_centimes bigint       NOT NULL CHECK (montant_total_centimes >= 0),
    cree_le                timestamptz  NOT NULL,
    expire_le              timestamptz  NOT NULL,
    -- Verrou optimiste : deux modifications concurrentes (paiement et expiration) ne peuvent pas réussir toutes les deux.
    version                integer      NOT NULL,
    -- Clé d'idempotence envoyée par le client (en-tête Idempotency-Key) : une requête rejouée ne réserve pas deux fois.
    cle_idempotence        varchar(100),
    UNIQUE (compte, cle_idempotence)
);

CREATE INDEX reservation_a_expirer ON reservation (expire_le) WHERE statut IN ('BLOQUEE', 'PAIEMENT_EN_COURS');

CREATE TABLE place_reservee (
    reservation_id uuid        NOT NULL REFERENCES reservation (id),
    place_id       uuid        NOT NULL,
    categorie      varchar(30) NOT NULL,
    prix_centimes  bigint      NOT NULL,
    PRIMARY KEY (reservation_id, place_id)
);

-- Le billet émis après paiement. Sa clé primaire est la place : filet de sécurité contre la survente,
-- même si une erreur de code laissait passer deux confirmations pour une même place (ADR 0013).
CREATE TABLE billet (
    place_id       uuid        PRIMARY KEY,
    reservation_id uuid        NOT NULL REFERENCES reservation (id),
    compte         varchar(64) NOT NULL,
    emis_le        timestamptz NOT NULL
);

-- Boîte d'envoi (outbox) : même modèle que le catalogue (ADR 0009), vidée par le relais vers reservation.evenements.
CREATE TABLE boite_envoi (
    id          uuid        PRIMARY KEY,
    cle         varchar(64) NOT NULL,
    type        varchar(60) NOT NULL,
    contenu     text        NOT NULL,
    traceparent varchar(55),
    cree_le     timestamptz NOT NULL DEFAULT now(),
    publie_le   timestamptz
);

CREATE INDEX boite_envoi_a_publier ON boite_envoi (cree_le) WHERE publie_le IS NULL;
