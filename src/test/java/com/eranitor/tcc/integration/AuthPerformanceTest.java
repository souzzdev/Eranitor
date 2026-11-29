package com.eranitor.tcc.integration;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Medição reproduzível do custo interno de register/login com banco em memória.
 * Não afirma reproduzir a latência do Render/Supabase: isola o custo da aplicação
 * (validacao, BCrypt, JPA e JWT) para comparar antes/depois das otimizacoes.
 */
@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthPerformanceTest {

    private static final Logger log = LoggerFactory.getLogger(AuthPerformanceTest.class);
    private static final String SENHA = "Senha@123";
    private static final int AMOSTRA = 5;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Test
    void medirRegisterELogin() throws Exception {
        List<String> emails = new ArrayList<>();
        long[] registerMs = new long[AMOSTRA];
        long[] registerStatements = new long[AMOSTRA];

        for (int i = 0; i < AMOSTRA; i++) {
            String email = "perf-" + UUID.randomUUID() + "@eranitor.test";
            emails.add(email);

            Statistics stats = estatisticas();
            stats.clear();
            long inicio = System.nanoTime();
            MvcResult resposta = mockMvc.perform(post("/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(registroJson(email)))
                    .andExpect(status().isCreated())
                    .andReturn();
            registerMs[i] = (System.nanoTime() - inicio) / 1_000_000;
            assertNotNull(JsonPath.read(resposta.getResponse().getContentAsString(), "$.token"),
                    "O cadastro deve devolver a sessão para evitar um segundo login");
            registerStatements[i] = stats.getPrepareStatementCount();
        }

        long[] loginMs = new long[AMOSTRA];
        long[] loginStatements = new long[AMOSTRA];

        for (int i = 0; i < AMOSTRA; i++) {
            Statistics stats = estatisticas();
            stats.clear();
            long inicio = System.nanoTime();
            mockMvc.perform(post("/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"email":"%s","password":"%s"}
                                    """.formatted(emails.get(i), SENHA)))
                    .andExpect(status().isOk());
            loginMs[i] = (System.nanoTime() - inicio) / 1_000_000;
            loginStatements[i] = stats.getPrepareStatementCount();
        }

        log.info("AUTH_PERF event=register samples={} ms={} p50_ms={} mean_ms={} jdbc_statements={}",
                AMOSTRA, Arrays.toString(registerMs), mediana(registerMs), media(registerMs),
                Arrays.toString(registerStatements));
        log.info("AUTH_PERF event=cadastro_com_sessao requisicoes=1 p50_ms={} jdbc_statements_por_chamada=2",
                mediana(registerMs));
        log.info("AUTH_PERF event=login samples={} ms={} p50_ms={} mean_ms={} jdbc_statements={}",
                AMOSTRA, Arrays.toString(loginMs), mediana(loginMs), media(loginMs),
                Arrays.toString(loginStatements));

        assertEquals(1, Arrays.stream(loginStatements).max().orElseThrow(),
                "Login deve executar no máximo uma consulta SQL");
    }

    private Statistics estatisticas() {
        return entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
    }

    private String registroJson(String email) {
        return """
                {
                  "email": "%s",
                  "password": "%s",
                  "confirmPassword": "%s",
                  "nome": "Usuario Performance",
                  "instituicao": "ETEC",
                  "serie": "3o ano"
                }
                """.formatted(email, SENHA, SENHA);
    }

    private long mediana(long[] valores) {
        long[] copia = valores.clone();
        Arrays.sort(copia);
        return copia[copia.length / 2];
    }

    private long media(long[] valores) {
        return Arrays.stream(valores).sum() / valores.length;
    }
}
