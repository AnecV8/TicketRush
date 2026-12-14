package fr.esgi.ticketrush.reservation.domaine;

import java.util.Objects;
import java.util.UUID;

/** Une place du stock, avec la catégorie et le prix reçus du catalogue (VenteProgrammee). */
public record PlaceReservee(UUID placeId, String categorie, long prixCentimes) {

    public PlaceReservee {
        Objects.requireNonNull(placeId, "placeId");
        Objects.requireNonNull(categorie, "categorie");
        if (prixCentimes < 0) {
            throw new RegleMetierNonRespectee("Un prix ne peut pas être négatif");
        }
    }
}
