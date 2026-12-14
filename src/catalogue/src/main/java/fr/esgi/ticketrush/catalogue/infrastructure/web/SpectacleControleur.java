package fr.esgi.ticketrush.catalogue.infrastructure.web;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import fr.esgi.ticketrush.catalogue.application.ConsulterCatalogue;
import fr.esgi.ticketrush.catalogue.application.ProgrammerSpectacle;
import fr.esgi.ticketrush.catalogue.application.ResumeSpectacle;
import fr.esgi.ticketrush.catalogue.domaine.CategorieDePlaces;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

/** Adaptateur HTTP : programmer un spectacle (organisateur) et consulter le catalogue (public). */
@RestController
@RequestMapping("/api/catalogue/spectacles")
class SpectacleControleur {

    private final ProgrammerSpectacle programmer;
    private final ConsulterCatalogue consulter;

    SpectacleControleur(ProgrammerSpectacle programmer, ConsulterCatalogue consulter) {
        this.programmer = programmer;
        this.consulter = consulter;
    }

    /** L'organisateur est celui du jeton (sub) : il ne peut pas programmer au nom d'un autre. */
    @PostMapping
    ResponseEntity<Map<String, UUID>> programmer(@Valid @RequestBody DemandeProgrammation corps, @AuthenticationPrincipal Jwt jeton) {
        UUID id = programmer.executer(new ProgrammerSpectacle.Demande(UUID.fromString(jeton.getSubject()), corps.titre(),
                corps.artiste(), corps.salle(), corps.lieu(), corps.debut(), corps.ouvertureVente(), corps.devise(),
                corps.categories().stream().map(c -> new CategorieDePlaces(c.nom(), c.prixCentimes(), c.nombrePlaces())).toList()));
        return ResponseEntity.created(URI.create("/api/catalogue/spectacles/" + id)).body(Map.of("id", id));
    }

    @GetMapping
    List<ResumeSpectacle> aVenir() {
        return consulter.spectaclesAVenir();
    }

    @GetMapping("/{id}")
    ResponseEntity<ResumeSpectacle> detail(@PathVariable UUID id) {
        return ResponseEntity.of(consulter.spectacle(id));
    }

    /** artiste et salle sont facultatifs. */
    record DemandeProgrammation(@NotBlank String titre, String artiste, String salle, @NotBlank String lieu, @NotNull Instant debut,
                                @NotNull Instant ouvertureVente, @NotBlank String devise,
                                @NotEmpty List<@Valid @NotNull Categorie> categories) {

        record Categorie(@NotBlank String nom, long prixCentimes, int nombrePlaces) {
        }
    }
}
