package fr.esgi.ticketrush.catalogue.infrastructure.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import fr.esgi.ticketrush.catalogue.domaine.RegleMetierNonRespectee;

/** Une règle métier non respectée est une erreur du client : 400 au format Problem Details (RFC 9457). */
@RestControllerAdvice
class GestionErreurs {

    @ExceptionHandler(RegleMetierNonRespectee.class)
    ProblemDetail regleNonRespectee(RegleMetierNonRespectee erreur) {
        ProblemDetail probleme = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, erreur.getMessage());
        probleme.setTitle("Demande refusée par le catalogue");
        return probleme;
    }
}
