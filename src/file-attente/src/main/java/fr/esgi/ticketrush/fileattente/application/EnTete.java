package fr.esgi.ticketrush.fileattente.application;

/** Un acheteur en tête de file, avec son rang (score dans l'ensemble trié). */
public record EnTete(String compte, double rang) {
}
