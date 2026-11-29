package com.eranitor.tcc.integration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P4: HSTS é um opt-in explícito. Só deve ser emitido quando a aplicação
 * estiver atrás de HTTPS de verdade (simulado aqui por secure(true)).
 */
@SpringBootTest(properties = "api.security.headers.hsts.enabled=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class HstsHabilitadoIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void comHttps_deveEmitirHstsSemPreloadOuSubdominios() throws Exception {
        mockMvc.perform(get("/materias/usuario/1").secure(true))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Strict-Transport-Security", containsString("max-age=31536000")))
                .andExpect(header().string("Strict-Transport-Security", not(containsString("includeSubDomains"))))
                .andExpect(header().string("Strict-Transport-Security", not(containsString("preload"))));
    }

    @Test
    void semHttps_naoDeveEmitirHsts() throws Exception {
        mockMvc.perform(get("/materias/usuario/1"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Strict-Transport-Security"));
    }
}
