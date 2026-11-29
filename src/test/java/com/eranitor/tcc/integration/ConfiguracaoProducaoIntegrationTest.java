package com.eranitor.tcc.integration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P4: simula os padrões de produção (sem origens CORS, documentação e HSTS
 * desligados, sem log de SQL) sobre o perfil de teste, sem tocar em ambiente real.
 */
@SpringBootTest(properties = {
        "cors.allowed-origins=",
        "cors.allowed-origin-patterns=",
        "api.security.docs.public=false",
        "springdoc.api-docs.enabled=false",
        "springdoc.swagger-ui.enabled=false",
        "api.security.headers.hsts.enabled=false",
        "spring.jpa.show-sql=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ConfiguracaoProducaoIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Value("${spring.jpa.show-sql}")
    private boolean showSql;

    @Value("${server.forward-headers-strategy}")
    private String forwardHeadersStrategy;

    @Value("${server.tomcat.remoteip.trusted-proxies:}")
    private String trustedProxies;

    @Value("${server.tomcat.remoteip.internal-proxies:}")
    private String internalProxies;

    @Test
    void corsSemOrigensConfiguradas_deveNegarQualquerOrigem() throws Exception {
        mockMvc.perform(get("/materias/usuario/1")
                        .header("Origin", "https://eranitor-web.vercel.app"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));

        mockMvc.perform(get("/materias/usuario/1")
                        .header("Origin", "http://localhost:4200"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void documentacaoDesligada_deveSerNegada() throws Exception {
        // denyAll() não define permitAll: para um visitante anônimo, o entry point
        // responde 401. O importante é não haver acesso à documentação.
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().is4xxClientError())
                .andExpect(result -> assertFalse(
                        result.getResponse().getContentAsString().contains("\"openapi\"")));
        mockMvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void hstsDesligado_naoDeveAparecerMesmoEmHttps() throws Exception {
        mockMvc.perform(get("/materias/usuario/1").secure(true))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Strict-Transport-Security"));
    }

    @Test
    void sqlNaoDeveSerLogado() {
        assertFalse(showSql, "show-sql precisa estar desligado por padrão");
    }

    @Test
    void headersDeProxy_devemSerDesconfiadosPorPadrao() {
        assertEquals("none", forwardHeadersStrategy,
                "sem confirmação do proxy, X-Forwarded-* não pode ser aceito");
        assertTrue(trustedProxies.isBlank(),
                "allowlist de proxy precisa ser informada explicitamente");
        assertTrue(internalProxies.isBlank(),
                "redes privadas padrão do Tomcat não podem ser confiadas implicitamente");
    }
}
