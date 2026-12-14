package fr.esgi.ticketrush.catalogue.domaine;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Agrégat du catalogue : un spectacle et les places mises en vente. Toutes les règles sont vérifiées à la
 * programmation, si bien qu'un spectacle enregistré est toujours valide.
 */
public final class Spectacle {

    /** Capacité maximale d'une vente (Q1). Au pire, le message VenteProgrammee fait alors environ 850 Ko, sous la limite de 1 Mio. */
    public static final int PLACES_MAX = 5_000;

    private static final int LONGUEUR_TEXTE_MAX = 200;
    private static final Pattern NOM_CATEGORIE = Pattern.compile("^[a-z][a-z0-9-]{0,29}$");
    private static final Pattern DEVISE = Pattern.compile("^[A-Z]{3}$");

    private final UUID id;
    private final UUID organisateurId;
    private final String titre;
    private final String artiste;
    private final String salle;
    private final String lieu;
    private final Instant debut;
    private final Instant ouvertureVente;
    private final String devise;
    private final List<Place> places;

    private Spectacle(UUID id, UUID organisateurId, String titre, String artiste, String salle, String lieu, Instant debut,
                      Instant ouvertureVente, String devise, List<Place> places) {
        this.id = id;
        this.organisateurId = organisateurId;
        this.titre = titre;
        this.artiste = artiste;
        this.salle = salle;
        this.lieu = lieu;
        this.debut = debut;
        this.ouvertureVente = ouvertureVente;
        this.devise = devise;
        this.places = List.copyOf(places);
    }

    /**
     * Programme la vente d'un spectacle. Les places sont créées ici, numérotées dans chaque catégorie
     * (« Fosse 0001 »…), avec un identifiant que la réservation reprendra tel quel.
     * L'artiste et la salle sont facultatifs ; le lieu est la ville.
     */
    public static Spectacle programmer(UUID organisateurId, String titre, String artiste, String salle, String lieu, Instant debut,
                                       Instant ouvertureVente, String devise, List<CategorieDePlaces> categories,
                                       Instant maintenant, Supplier<UUID> nouvelIdentifiant) {
        exiger(organisateurId != null, "L'organisateur est obligatoire");
        String titreNettoye = texte(titre, "titre");
        String artisteNettoye = texteFacultatif(artiste, "artiste");
        String salleNettoyee = texteFacultatif(salle, "salle");
        String lieuNettoye = texte(lieu, "lieu");
        exiger(debut != null && ouvertureVente != null, "Le début du spectacle et l'ouverture de la vente sont obligatoires");
        exiger(ouvertureVente.isAfter(maintenant), "L'ouverture de la vente doit être dans le futur");
        exiger(debut.isAfter(ouvertureVente), "Le spectacle doit commencer après l'ouverture de la vente");
        exiger(devise != null && DEVISE.matcher(devise).matches(), "La devise doit être un code ISO 4217, par exemple EUR");
        exiger(categories != null && !categories.isEmpty(), "Au moins une catégorie de places est obligatoire");

        Set<String> noms = new HashSet<>();
        long total = 0;
        for (CategorieDePlaces categorie : categories) {
            exiger(categorie.nom() != null && NOM_CATEGORIE.matcher(categorie.nom()).matches(),
                    "Nom de catégorie invalide : minuscules, chiffres et tirets, 30 caractères au plus");
            exiger(noms.add(categorie.nom()), "Catégorie en double : " + categorie.nom());
            exiger(categorie.prixCentimes() >= 0, "Le prix ne peut pas être négatif");
            exiger(categorie.nombrePlaces() >= 1, "Chaque catégorie doit avoir au moins une place");
            total += categorie.nombrePlaces();
        }
        exiger(total <= PLACES_MAX, "Au plus " + PLACES_MAX + " places par vente");

        List<Place> places = new ArrayList<>((int) total);
        for (CategorieDePlaces categorie : categories) {
            String prefixe = categorie.nom().substring(0, 1).toUpperCase(Locale.ROOT) + categorie.nom().substring(1);
            for (int numero = 1; numero <= categorie.nombrePlaces(); numero++) {
                places.add(new Place(nouvelIdentifiant.get(), "%s %04d".formatted(prefixe, numero),
                        categorie.nom(), categorie.prixCentimes()));
            }
        }
        return new Spectacle(nouvelIdentifiant.get(), organisateurId, titreNettoye, artisteNettoye, salleNettoyee, lieuNettoye,
                debut, ouvertureVente, devise, places);
    }

    /** Recrée un spectacle déjà validé à partir de la base, sans repasser par les règles de programmation. */
    public static Spectacle reconstituer(UUID id, UUID organisateurId, String titre, String artiste, String salle, String lieu,
                                         Instant debut, Instant ouvertureVente, String devise, List<Place> places) {
        return new Spectacle(id, organisateurId, titre, artiste, salle, lieu, debut, ouvertureVente, devise, places);
    }

    public VenteProgrammee venteProgrammee(Instant programmeeLe) {
        return new VenteProgrammee(id, organisateurId, titre, artiste, salle, lieu, debut, ouvertureVente, devise, places, programmeeLe);
    }

    private static String texte(String valeur, String champ) {
        exiger(valeur != null && !valeur.isBlank(), "Le champ " + champ + " est obligatoire");
        String nettoye = valeur.strip();
        exiger(nettoye.length() <= LONGUEUR_TEXTE_MAX, "Le champ " + champ + " dépasse " + LONGUEUR_TEXTE_MAX + " caractères");
        return nettoye;
    }

    /** Un champ facultatif vide ou absent est enregistré comme absent (null). */
    private static String texteFacultatif(String valeur, String champ) {
        return valeur == null || valeur.isBlank() ? null : texte(valeur, champ);
    }

    private static void exiger(boolean condition, String message) {
        if (!condition) {
            throw new RegleMetierNonRespectee(message);
        }
    }

    public UUID id() { return id; }
    public UUID organisateurId() { return organisateurId; }
    public String titre() { return titre; }
    public String artiste() { return artiste; }
    public String salle() { return salle; }
    public String lieu() { return lieu; }
    public Instant debut() { return debut; }
    public Instant ouvertureVente() { return ouvertureVente; }
    public String devise() { return devise; }
    public List<Place> places() { return places; }
}
