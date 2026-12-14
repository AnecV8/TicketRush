package fr.esgi.ticketrush.catalogue.application;

import java.text.Normalizer;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Service;

/**
 * Cas d'utilisation public : rechercher parmi les spectacles à venir par date, lieu et artiste.
 * La recherche filtre la liste déjà en cache (ADR 0011) : elle n'ajoute aucune lecture de PostgreSQL au pic (Q14).
 */
@Service
public class RechercherSpectacles {

    /** Une date de recherche est un jour à l'heure de Paris. */
    static final ZoneId FUSEAU = ZoneId.of("Europe/Paris");

    private final ConsulterCatalogue catalogue;

    public RechercherSpectacles(ConsulterCatalogue catalogue) {
        this.catalogue = catalogue;
    }

    /** Chaque critère est facultatif ; sans critère, ce sont tous les spectacles à venir. */
    public List<ResumeSpectacle> rechercher(Criteres criteres) {
        return catalogue.spectaclesAVenir().stream().filter(criteres::retient).toList();
    }

    /** Le lieu cherche dans la ville et dans la salle ; l'artiste, dans l'artiste. */
    public record Criteres(LocalDate date, String lieu, String artiste) {

        boolean retient(ResumeSpectacle spectacle) {
            return (date == null || date.equals(LocalDate.ofInstant(spectacle.debut(), FUSEAU)))
                    && (vide(lieu) || contient(spectacle.lieu(), lieu) || contient(spectacle.salle(), lieu))
                    && (vide(artiste) || contient(spectacle.artiste(), artiste));
        }
    }

    private static boolean vide(String texte) {
        return texte == null || texte.isBlank();
    }

    /** Sans tenir compte des majuscules ni des accents : « zenith » trouve « Zénith ». */
    private static boolean contient(String texte, String recherche) {
        return texte != null && simplifier(texte).contains(simplifier(recherche.strip()));
    }

    private static String simplifier(String texte) {
        return Normalizer.normalize(texte, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }
}
