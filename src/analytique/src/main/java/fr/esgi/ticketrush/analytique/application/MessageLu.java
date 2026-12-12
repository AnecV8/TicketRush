package fr.esgi.ticketrush.analytique.application;

import fr.esgi.ticketrush.analytique.domaine.Evenement;

/** Ce que l'adaptateur Kafka a compris d'un message : un fait utile, un type ignoré, ou un message rejeté. */
public sealed interface MessageLu {

    /** Un événement utile, conforme à son contrat. */
    record Utile(Evenement evenement) implements MessageLu {
    }

    /** Un type que l'analytique n'utilise pas (lecteur tolérant, section 8). */
    record NonUtilise(String type) implements MessageLu {
    }

    /**
     * Illisible ou non conforme à son contrat : gardé avec son contenu brut, sans bloquer la partition.
     * Repéré par sa position dans Redpanda (topic, partition, offset) : le relire ne le range pas deux fois.
     */
    record Rejete(String topic, int partition, long offset, String motif, String contenu) implements MessageLu {
    }
}
