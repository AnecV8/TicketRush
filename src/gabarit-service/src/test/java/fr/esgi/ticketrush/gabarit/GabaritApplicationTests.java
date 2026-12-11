package fr.esgi.ticketrush.gabarit;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class GabaritApplicationTests {

    @Autowired
    MockMvc mockMvc;

    @Test
    void repondAuPing() throws Exception {
        mockMvc.perform(get("/api/gabarit/ping"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.service").value("gabarit"))
                .andExpect(jsonPath("$.heure").exists());
    }

    @Test
    void exposeLaSondeDeDisponibilite() throws Exception {
        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }
}