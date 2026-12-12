-- Mouvements de la file d'attente par spectacle et par minute du fait métier (ADR 0007, R6).
-- Ni compte ni rang : l'analytique n'en a pas besoin, elle ne les garde donc pas.
CREATE TABLE file_par_minute (
    spectacle_id uuid        NOT NULL,
    minute       timestamptz NOT NULL,
    entrees      bigint      NOT NULL,
    doublons     bigint      NOT NULL,
    admis        bigint      NOT NULL,
    PRIMARY KEY (spectacle_id, minute)
);
