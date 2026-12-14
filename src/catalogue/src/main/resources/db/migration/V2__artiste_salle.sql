-- Artiste et salle du spectacle, pour la recherche par artiste et par lieu. Facultatifs : les spectacles
-- déjà programmés n'en ont pas. Le lieu reste la ville ; le plan de salle, ce sont les catégories et leurs places.

ALTER TABLE spectacle ADD COLUMN artiste varchar(200);
ALTER TABLE spectacle ADD COLUMN salle   varchar(200);
