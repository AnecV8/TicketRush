package fr.esgi.ticketrush.analytique.infrastructure.evenements;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import fr.esgi.ticketrush.analytique.application.MessageLu;
import fr.esgi.ticketrush.analytique.application.TraiterLot;
import fr.esgi.ticketrush.analytique.domaine.Evenement;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.metrics.DoubleHistogram;
import io.opentelemetry.api.metrics.LongCounter;
import io.opentelemetry.api.metrics.Meter;

/**
 * Écouteur par lot (ADR 0007, §1) : un lot de messages, une transaction, puis l'offset. Les métriques sont
 * enregistrées après le retour de TraiterLot, donc après la validation de la transaction (Q6).
 */
@Component
class EcouteEvenements {

    private static final Logger JOURNAL = LoggerFactory.getLogger(EcouteEvenements.class);
    private static final AttributeKey<String> MOTIF = AttributeKey.stringKey("motif");
    private static final List<Double> SEAUX_DELAI = List.of(0.1, 0.25, 0.5, 0.75, 1.0, 1.5, 2.0, 3.0, 4.0, 5.0, 7.5, 10.0, 30.0, 60.0);

    private final LecteurEvenements lecteur;
    private final TraiterLot traiter;
    private final Clock horloge;
    private final DoubleHistogram delai;
    private final LongCounter ignores;

    EcouteEvenements(LecteurEvenements lecteur, TraiterLot traiter, Clock horloge) {
        this.lecteur = lecteur;
        this.traiter = traiter;
        this.horloge = horloge;
        Meter mesures = GlobalOpenTelemetry.getMeter("ticketrush.analytique");
        this.delai = mesures.histogramBuilder("ticketrush.analytique.vente.delai")
                .setDescription("Délai entre une vente confirmée (champ time) et sa prise en compte dans les agrégats (Q6)")
                .setUnit("s")
                // Seaux en secondes autour du seuil de Q6 (4 s) : ceux par défaut (0, 5, 10, 25…) feraient lire 4,75 s au p95.
                .setExplicitBucketBoundariesAdvice(SEAUX_DELAI)
                .build();
        this.ignores = mesures.counterBuilder("ticketrush.analytique.evenements.ignores")
                .setDescription("Événements écartés, par motif : déjà traités, non utilisés, rejetés (Q9)")
                .build();
    }

    @KafkaListener(topics = {"${ticketrush.analytique.topics.catalogue}", "${ticketrush.analytique.topics.reservation}",
            "${ticketrush.analytique.topics.file-attente}"},
            batch = "true")
    void recevoir(List<ConsumerRecord<String, String>> lot) {
        List<MessageLu> lus = lot.stream().map(lecteur::lire).toList();
        lus.stream().filter(MessageLu.Rejete.class::isInstance).map(MessageLu.Rejete.class::cast).forEach(rejet ->
                JOURNAL.error("Événement rejeté ({}, partition {}, offset {}) : {}",
                        rejet.topic(), rejet.partition(), rejet.offset(), rejet.motif()));

        TraiterLot.Bilan bilan = traiter.traiter(lus);

        Instant valide = horloge.instant();
        for (Evenement.VenteConfirmee vente : bilan.ventesComptees()) {
            delai.record(Duration.between(vente.time(), valide).toMillis() / 1000.0);
        }
        compter("deja_traite", bilan.dejaTraites());
        compter("non_utilise", bilan.nonUtilises());
        compter("rejete", bilan.rejetes());
    }

    private void compter(String motif, int nombre) {
        if (nombre > 0) {
            ignores.add(nombre, Attributes.of(MOTIF, motif));
        }
    }
}
