package fr.esgi.ticketrush.catalogue.infrastructure.evenements;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import fr.esgi.ticketrush.catalogue.application.BoiteEnvoi;
import fr.esgi.ticketrush.catalogue.domaine.VenteProgrammee;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import tools.jackson.databind.json.JsonMapper;

/**
 * Écrit l'événement, déjà mis dans son enveloppe (section 8), dans la table boite_envoi. Appelée dans la
 * transaction du cas d'utilisation : le spectacle et son événement sont enregistrés ensemble ou pas du tout.
 */
@Component
class BoiteEnvoiJdbc implements BoiteEnvoi {

    static final String SOURCE = "catalogue";

    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    BoiteEnvoiJdbc(JdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public void deposer(VenteProgrammee evenement) {
        UUID id = UUID.randomUUID();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("spectacleId", evenement.spectacleId().toString());
        data.put("organisateurId", evenement.organisateurId().toString());
        data.put("titre", evenement.titre());
        data.put("lieu", evenement.lieu());
        data.put("debut", evenement.debut().toString());
        data.put("ouvertureVente", evenement.ouvertureVente().toString());
        data.put("devise", evenement.devise());
        data.put("places", evenement.places().stream().map(place -> Map.of(
                "placeId", place.placeId().toString(),
                "libelle", place.libelle(),
                "categorie", place.categorie(),
                "prixCentimes", place.prixCentimes())).toList());

        Map<String, Object> enveloppe = new LinkedHashMap<>();
        enveloppe.put("id", id.toString());
        enveloppe.put("type", "VenteProgrammee");
        enveloppe.put("version", 1);
        enveloppe.put("source", SOURCE);
        enveloppe.put("time", evenement.programmeeLe().toString());
        enveloppe.put("data", data);

        jdbc.update("INSERT INTO boite_envoi (id, cle, type, contenu, traceparent) VALUES (?, ?, ?, ?, ?)",
                id, evenement.spectacleId().toString(), "VenteProgrammee", json.writeValueAsString(enveloppe), traceparentCourant());
    }

    /** Contexte de trace de la requête en cours, au format W3C (null hors trace, par exemple dans les tests). */
    static String traceparentCourant() {
        Map<String, String> entetes = new HashMap<>();
        W3CTraceContextPropagator.getInstance().inject(Context.current(), entetes, Map::put);
        return entetes.get("traceparent");
    }
}
