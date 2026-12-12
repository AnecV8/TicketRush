package fr.esgi.ticketrush.passerelle.infrastructure.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;

/**
 * Un service en aval injoignable (arrêté, en redémarrage, nom inconnu) n'est pas une erreur de la passerelle :
 * elle répond 502 au format Problem Details (RFC 9457), sans exposer l'adresse interne du service.
 */
@RestControllerAdvice
class GestionServiceInjoignable {

    private static final Logger JOURNAL = LoggerFactory.getLogger(GestionServiceInjoignable.class);

    @ExceptionHandler(ResourceAccessException.class)
    ProblemDetail serviceInjoignable(ResourceAccessException erreur) {
        JOURNAL.warn("Service en aval injoignable : {}", erreur.getMessage());
        ProblemDetail probleme = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY,
                "Le service demandé est momentanément indisponible. Réessayez plus tard.");
        probleme.setTitle("Service indisponible");
        return probleme;
    }
}
