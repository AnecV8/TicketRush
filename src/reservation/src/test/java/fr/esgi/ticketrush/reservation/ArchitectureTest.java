package fr.esgi.ticketrush.reservation;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Fonction de fitness sur les dépendances (Q10) : lancée par mvn verify, donc en CI.
 */
@AnalyzeClasses(packagesOf = ReservationApplication.class, importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule le_domaine_ne_depend_ni_du_framework_ni_des_autres_couches =
            noClasses().that().resideInAPackage("..domaine..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "..application..",
                            "..infrastructure..",
                            "org.springframework..",
                            "jakarta.persistence..",
                            "org.apache.kafka..")
                    .because("le domaine reste du Java pur, testable sans Spring ni base");

    @ArchTest
    static final ArchRule l_application_ne_depend_pas_de_l_infrastructure =
            noClasses().that().resideInAPackage("..application..")
                    .should().dependOnClassesThat().resideInAPackage("..infrastructure..")
                    .because("les adaptateurs (web, base, Kafka) dépendent de l'application, pas l'inverse");

    @ArchTest
    static final ArchRule pas_de_cycle_entre_les_paquets =
            slices().matching("fr.esgi.ticketrush.*.(*)..")
                    .should().beFreeOfCycles();
}