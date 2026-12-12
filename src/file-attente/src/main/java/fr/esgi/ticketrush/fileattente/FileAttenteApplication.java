package fr.esgi.ticketrush.fileattente;

import java.time.Clock;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class FileAttenteApplication {

    public static void main(String[] args) {
        SpringApplication.run(FileAttenteApplication.class, args);
    }

    @Bean
    Clock horloge() {
        return Clock.systemUTC();
    }
}