package fr.esgi.ticketrush.analytique;

import java.time.Clock;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class AnalytiqueApplication {

    public static void main(String[] args) {
        SpringApplication.run(AnalytiqueApplication.class, args);
    }

    @Bean
    Clock horloge() {
        return Clock.systemUTC();
    }
}
