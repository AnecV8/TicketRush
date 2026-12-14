package fr.esgi.ticketrush.reservation.infrastructure.evenements;

import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import fr.esgi.ticketrush.reservation.application.BoiteEnvoi;
import fr.esgi.ticketrush.reservation.domaine.StockEpuise;
import fr.esgi.ticketrush.reservation.domaine.VenteConfirmee;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import tools.jackson.databind.json.JsonMapper;

/**
 * Écrit l'événement, mis dans son enveloppe (section 8), dans la table boite_envoi. Appelée dans la transaction de
 * la saga : la vente et son événement sont enregistrés ensemble ou pas du tout. Clé Kafka fixée par chaque contrat :
 * reservationId pour VenteConfirmee, spectacleId pour StockEpuise.
 */
@Component
class BoiteEnvoiJdbc implements BoiteEnvoi {

    static final String SOURCE = "reservation";

    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    BoiteEnvoiJdbc(JdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public void deposer(VenteConfirmee evenement) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("reservationId", evenement.reservationId().toString());
        data.put("spectacleId", evenement.spectacleId().toString());
        data.put("places", evenement.places().stream().map(place -> Map.of(
                "placeId", place.placeId().toString(),
                "categorie", place.categorie(),
                "prixCentimes", place.prixCentimes())).toList());
        data.put("montantTotalCentimes", evenement.montantTotalCentimes());
        data.put("devise", evenement.devise());
        ecrire("VenteConfirmee", evenement.reservationId().toString(), evenement.confirmeeLe(), data);
    }

    @Override
    public void deposer(StockEpuise evenement) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("spectacleId", evenement.spectacleId().toString());
        data.put("placesVendues", evenement.placesVendues());
        ecrire("StockEpuise", evenement.spectacleId().toString(), evenement.epuiseLe(), data);
    }

    private void ecrire(String type, String cle, Instant moment, Map<String, Object> data) {
        UUID id = UUID.randomUUID();
        Map<String, Object> enveloppe = new LinkedHashMap<>();
        enveloppe.put("id", id.toString());
        enveloppe.put("type", type);
        enveloppe.put("version", 1);
        enveloppe.put("source", SOURCE);
        enveloppe.put("time", moment.toString());
        enveloppe.put("data", data);
        jdbc.update("INSERT INTO boite_envoi (id, cle, type, contenu, traceparent) VALUES (?, ?, ?, ?, ?)",
                id, cle, type, json.writeValueAsString(enveloppe), traceparentCourant());
    }

    /** Contexte de trace de la requête en cours, au format W3C (null hors trace, par exemple dans les tests). */
    static String traceparentCourant() {
        Map<String, String> entetes = new HashMap<>();
        W3CTraceContextPropagator.getInstance().inject(Context.current(), entetes, Map::put);
        return entetes.get("traceparent");
    }
}
