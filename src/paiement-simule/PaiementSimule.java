import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Prestataire de paiement simulé et volontairement instable (contrainte T5 du sujet). Un seul fichier, aucune
 * dépendance : lancé par « java PaiementSimule.java ». Réglages par variables d'environnement :
 * <ul>
 *   <li>TAUX_REFUS (0.1) : part des paiements refusés (carte refusée), réponse 200 statut REFUSE ;</li>
 *   <li>TAUX_PANNE (0.0) : part des requêtes en erreur 503 ;</li>
 *   <li>LATENCE_MS (100) : temps de réponse ; au-delà de 2 s, la réservation abandonne (délai dépassé).</li>
 * </ul>
 * Idempotent : la même clé Idempotency-Key renvoie toujours la même réponse, sans débiter deux fois.
 * Pour la démonstration de Q3, on peut aussi l'arrêter : docker compose stop paiement-simule.
 */
public class PaiementSimule {

    private static final double TAUX_REFUS = Double.parseDouble(System.getenv().getOrDefault("TAUX_REFUS", "0.1"));
    private static final double TAUX_PANNE = Double.parseDouble(System.getenv().getOrDefault("TAUX_PANNE", "0.0"));
    private static final long LATENCE_MS = Long.parseLong(System.getenv().getOrDefault("LATENCE_MS", "100"));
    private static final Map<String, String> DEJA_TRAITES = new ConcurrentHashMap<>();

    public static void main(String[] args) throws IOException {
        HttpServer serveur = HttpServer.create(new InetSocketAddress(8080), 0);
        serveur.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        serveur.createContext("/sante", echange -> repondre(echange, 200, "{\"statut\":\"UP\"}"));
        serveur.createContext("/paiements", PaiementSimule::payer);
        serveur.start();
        System.out.printf("Prestataire simulé prêt : refus %.0f %%, panne %.0f %%, latence %d ms%n",
                TAUX_REFUS * 100, TAUX_PANNE * 100, LATENCE_MS);
    }

    private static void payer(HttpExchange echange) throws IOException {
        echange.getRequestBody().readAllBytes();
        if (!"POST".equals(echange.getRequestMethod())) {
            repondre(echange, 405, "{}");
            return;
        }
        String cle = echange.getRequestHeaders().getFirst("Idempotency-Key");
        if (cle == null || cle.isBlank()) {
            repondre(echange, 400, "{\"motif\":\"Idempotency-Key obligatoire\"}");
            return;
        }
        try {
            Thread.sleep(LATENCE_MS);
        } catch (InterruptedException interruption) {
            Thread.currentThread().interrupt();
        }
        String deja = DEJA_TRAITES.get(cle);
        if (deja != null) {
            repondre(echange, 200, deja);
            return;
        }
        ThreadLocalRandom hasard = ThreadLocalRandom.current();
        if (hasard.nextDouble() < TAUX_PANNE) {
            repondre(echange, 503, "{\"motif\":\"panne simulée\"}"); // non mémorisé : un nouvel essai peut réussir
            return;
        }
        String reponse = hasard.nextDouble() < TAUX_REFUS
                ? "{\"statut\":\"REFUSE\",\"motif\":\"carte refusée\"}"
                : "{\"statut\":\"ACCEPTE\",\"transactionId\":\"" + UUID.randomUUID() + "\"}";
        String premiere = DEJA_TRAITES.putIfAbsent(cle, reponse);
        repondre(echange, 200, premiere != null ? premiere : reponse);
    }

    private static void repondre(HttpExchange echange, int code, String corps) throws IOException {
        byte[] octets = corps.getBytes(StandardCharsets.UTF_8);
        echange.getResponseHeaders().set("Content-Type", "application/json");
        echange.sendResponseHeaders(code, octets.length);
        try (OutputStream sortie = echange.getResponseBody()) {
            sortie.write(octets);
        }
    }
}
