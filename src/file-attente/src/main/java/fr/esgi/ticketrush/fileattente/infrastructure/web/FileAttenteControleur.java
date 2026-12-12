package fr.esgi.ticketrush.fileattente.infrastructure.web;

import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import fr.esgi.ticketrush.fileattente.application.EntrerDansLaFile;
import fr.esgi.ticketrush.fileattente.application.PlaceDansLaFile;

/** Adaptateur HTTP : le compte est celui du jeton d'accès (sub), jamais un paramètre de la requête. */
@RestController
@RequestMapping("/api/file-attente/ventes/{spectacleId}")
class FileAttenteControleur {

    private final EntrerDansLaFile file;

    FileAttenteControleur(EntrerDansLaFile file) {
        this.file = file;
    }

    @PostMapping("/entree")
    PlaceDansLaFile entrer(@PathVariable UUID spectacleId, @AuthenticationPrincipal Jwt jeton) {
        return file.entrer(spectacleId, jeton.getSubject());
    }

    @GetMapping("/position")
    ResponseEntity<PlaceDansLaFile> position(@PathVariable UUID spectacleId, @AuthenticationPrincipal Jwt jeton) {
        return ResponseEntity.of(file.consulter(spectacleId, jeton.getSubject()));
    }
}
