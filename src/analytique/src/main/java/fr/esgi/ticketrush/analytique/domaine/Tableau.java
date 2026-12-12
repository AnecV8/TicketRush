package fr.esgi.ticketrush.analytique.domaine;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Ce que voit l'organisateur d'un spectacle, à un instant donné (ADR 0007, §4) : totaux, ventes par catégorie
 * et par minute, et état de la file d'attente. Deux tableaux égaux ne valent pas un nouvel envoi.
 */
public record Tableau(UUID spectacleId, String titre, long places, long montantCentimes,
                      List<Categorie> parCategorie, List<Minute> parMinute, File file) {

    public Tableau {
        parCategorie = List.copyOf(parCategorie);
        parMinute = List.copyOf(parMinute);
    }

    /**
     * File d'attente : totaux et détail par minute. « En attente » = entrées moins admissions : la file ne publie
     * pas les abandons (ADR 0010), et un événement perdu pendant une panne de Redpanda n'est pas compté.
     */
    public record File(long entrees, long doublons, long admis, long enAttente, List<MinuteFile> parMinute) {

        public File {
            parMinute = List.copyOf(parMinute);
        }

        public static File de(List<MinuteFile> parMinute) {
            long entrees = parMinute.stream().mapToLong(MinuteFile::entrees).sum();
            long doublons = parMinute.stream().mapToLong(MinuteFile::doublons).sum();
            long admis = parMinute.stream().mapToLong(MinuteFile::admis).sum();
            return new File(entrees, doublons, admis, Math.max(0, entrees - admis), parMinute);
        }
    }

    public record MinuteFile(Instant minute, long entrees, long doublons, long admis) {
    }

    public record Categorie(String categorie, long places, long montantCentimes) {
    }

    public record Minute(Instant minute, long places, long montantCentimes) {
    }

    /** Totaux calculés à partir des catégories : un seul endroit pour les additions. */
    public static Tableau de(UUID spectacleId, String titre, List<Categorie> parCategorie, List<Minute> parMinute,
                             List<MinuteFile> file) {
        long places = parCategorie.stream().mapToLong(Categorie::places).sum();
        long montant = parCategorie.stream().mapToLong(Categorie::montantCentimes).sum();
        return new Tableau(spectacleId, titre, places, montant, parCategorie, parMinute, File.de(file));
    }
}
