package fr.esgi.ticketrush.analytique.infrastructure.evenements;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;

import fr.esgi.ticketrush.analytique.application.MessageLu;
import fr.esgi.ticketrush.analytique.domaine.Evenement;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Lecteur tolérant (section 8) : il ne lit que les champs utiles des contrats VenteProgrammee (catalogue),
 * VenteConfirmee (réservation) et des trois événements de la file d'attente, ignore les autres types et les champs inconnus. Un message illisible ou auquel
 * manque un champ obligatoire est rejeté, jamais deviné : un prix absent ne devient pas 0.
 */
@Component
class LecteurEvenements {

    private final JsonMapper json;

    LecteurEvenements(JsonMapper json) {
        this.json = json;
    }

    MessageLu lire(ConsumerRecord<String, String> message) {
        try {
            JsonNode enveloppe = json.readTree(message.value());
            String type = enveloppe.path("type").asString("");
            return switch (type) {
                case "VenteProgrammee" -> new MessageLu.Utile(venteProgrammee(enveloppe));
                case "VenteConfirmee" -> new MessageLu.Utile(venteConfirmee(enveloppe));
                case "AcheteurEntreDansLaFile" -> new MessageLu.Utile(
                        new Evenement.AcheteurEntre(uuid(enveloppe, "id"), instant(enveloppe, "time"), spectacle(enveloppe)));
                case "EntreeEnDoubleRamenee" -> new MessageLu.Utile(
                        new Evenement.EntreeEnDouble(uuid(enveloppe, "id"), instant(enveloppe, "time"), spectacle(enveloppe)));
                case "AcheteurAdmis" -> new MessageLu.Utile(
                        new Evenement.AcheteurAdmis(uuid(enveloppe, "id"), instant(enveloppe, "time"), spectacle(enveloppe)));
                default -> new MessageLu.NonUtilise(type);
            };
        } catch (RuntimeException erreur) {
            return new MessageLu.Rejete(message.topic(), message.partition(), message.offset(),
                    erreur.getClass().getSimpleName() + " : " + erreur.getMessage(), String.valueOf(message.value()));
        }
    }

    private static Evenement.VenteProgrammee venteProgrammee(JsonNode enveloppe) {
        JsonNode data = obligatoire(enveloppe, "data");
        return new Evenement.VenteProgrammee(uuid(enveloppe, "id"), instant(enveloppe, "time"),
                uuid(data, "spectacleId"), uuid(data, "organisateurId"), texte(data, "titre"));
    }

    private static Evenement.VenteConfirmee venteConfirmee(JsonNode enveloppe) {
        JsonNode data = obligatoire(enveloppe, "data");
        JsonNode places = obligatoire(data, "places");
        if (!places.isArray() || places.isEmpty()) {
            throw new IllegalArgumentException("places doit être une liste non vide");
        }
        List<Evenement.PlaceVendue> vendues = new ArrayList<>();
        for (JsonNode place : places) {
            JsonNode prix = obligatoire(place, "prixCentimes");
            if (!prix.isIntegralNumber() || prix.asLong() < 0) {
                throw new IllegalArgumentException("prixCentimes doit être un entier positif");
            }
            vendues.add(new Evenement.PlaceVendue(texte(place, "categorie"), prix.asLong()));
        }
        return new Evenement.VenteConfirmee(uuid(enveloppe, "id"), instant(enveloppe, "time"),
                uuid(data, "spectacleId"), vendues);
    }

    private static UUID spectacle(JsonNode enveloppe) {
        return uuid(obligatoire(enveloppe, "data"), "spectacleId");
    }

    private static JsonNode obligatoire(JsonNode noeud, String champ) {
        JsonNode valeur = noeud.get(champ);
        if (valeur == null || valeur.isNull()) {
            throw new IllegalArgumentException("champ obligatoire absent : " + champ);
        }
        return valeur;
    }

    private static String texte(JsonNode noeud, String champ) {
        JsonNode valeur = obligatoire(noeud, champ);
        if (!valeur.isString() || valeur.asString().isBlank()) {
            throw new IllegalArgumentException("texte attendu : " + champ);
        }
        return valeur.asString();
    }

    private static UUID uuid(JsonNode noeud, String champ) {
        return UUID.fromString(texte(noeud, champ));
    }

    private static Instant instant(JsonNode noeud, String champ) {
        return Instant.parse(texte(noeud, champ));
    }
}
