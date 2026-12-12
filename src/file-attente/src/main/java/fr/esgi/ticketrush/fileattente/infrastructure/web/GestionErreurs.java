package fr.esgi.ticketrush.fileattente.infrastructure.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import fr.esgi.ticketrush.fileattente.application.VenteInconnue;
import fr.esgi.ticketrush.fileattente.domaine.EntreeRefusee;

/** Erreurs du client au format Problem Details (RFC 9457). */
@RestControllerAdvice
class GestionErreurs {

    @ExceptionHandler(VenteInconnue.class)
    ProblemDetail venteInconnue(VenteInconnue erreur) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, erreur.getMessage());
    }

    @ExceptionHandler(EntreeRefusee.class)
    ProblemDetail entreeRefusee(EntreeRefusee erreur) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, erreur.getMessage());
    }
}
