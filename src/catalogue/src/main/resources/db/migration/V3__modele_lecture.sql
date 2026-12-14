-- Modèle de lecture du catalogue (CQRS, ADR 0011) : une ligne par spectacle, catégories déjà résumées,
-- pour lire sans regrouper les places. Alimenté par la projection de VenteProgrammee, dans la même transaction
-- que le modèle d'écriture (tables spectacle et place).

CREATE TABLE spectacle_lecture (
    id              uuid         PRIMARY KEY,
    titre           varchar(200) NOT NULL,
    artiste         varchar(200),
    salle           varchar(200),
    lieu            varchar(200) NOT NULL,
    debut           timestamptz  NOT NULL,
    ouverture_vente timestamptz  NOT NULL,
    devise          char(3)      NOT NULL,
    -- [{"nom": "fosse", "prixCentimes": 4500, "nombrePlaces": 3000}, …], triées par nom
    categories      jsonb        NOT NULL
);

CREATE INDEX spectacle_lecture_a_venir ON spectacle_lecture (debut);

-- Spectacles déjà programmés : le modèle de lecture est rempli une fois à partir du modèle d'écriture.
INSERT INTO spectacle_lecture (id, titre, artiste, salle, lieu, debut, ouverture_vente, devise, categories)
SELECT s.id, s.titre, s.artiste, s.salle, s.lieu, s.debut, s.ouverture_vente, s.devise,
       (SELECT jsonb_agg(jsonb_build_object('nom', c.categorie, 'prixCentimes', c.prix, 'nombrePlaces', c.nombre)
                         ORDER BY c.categorie)
        FROM (SELECT categorie, min(prix_centimes) AS prix, count(*) AS nombre
              FROM place WHERE spectacle_id = s.id GROUP BY categorie) c)
FROM spectacle s;
