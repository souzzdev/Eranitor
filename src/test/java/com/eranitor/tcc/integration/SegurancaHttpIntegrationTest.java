package com.eranitor.tcc.integration;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.eranitor.tcc.infra.security.TokenService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P4: evidências executáveis de CORS, headers, rotas públicas/privadas,
 * JWT inválido e não exposição de detalhes internos em erros.
 *
 * Perfil de teste: H2 em memória e chaves fictícias; nada externo é contatado.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SegurancaHttpIntegrationTest {

    private static final String ORIGEM_PERMITIDA = "http://localhost:4200";
    private static final String SENHA = "Senha@123";
    private static final byte[] CHAVE_TESTE =
            Base64.getDecoder().decode("ZK6CVax3EmeiXT24c+GjE6Xs5ilwUalQFTg72ddq0yQ=");
    private static final byte[] CHAVE_ERRADA =
            "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUV".getBytes(StandardCharsets.UTF_8);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CorsConfigurationSource corsConfigurationSource;

    @Test
    void cors_deveAceitarSomenteOrigemConfiguradaSemCredenciais() throws Exception {
        mockMvc.perform(get("/v3/api-docs").header("Origin", ORIGEM_PERMITIDA))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", ORIGEM_PERMITIDA))
                .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));
    }

    @Test
    void cors_deveRejeitarOrigemNaoConfigurada() throws Exception {
        mockMvc.perform(get("/v3/api-docs").header("Origin", "https://site-malicioso.example"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void cors_preflight_devePermitirMetodosSemCredenciais() throws Exception {
        MvcResult resultado = mockMvc.perform(options("/materias/usuario/1")
                        .header("Origin", ORIGEM_PERMITIDA)
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "Authorization, Content-Type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", ORIGEM_PERMITIDA))
                .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"))
                .andReturn();

        String metodos = resultado.getResponse().getHeader("Access-Control-Allow-Methods");
        assertNotNull(metodos, "Preflight deve devolver os métodos aceitos");
        assertTrue(metodos.contains("POST"));
        assertFalse(resultado.getResponse().getHeader("Access-Control-Allow-Origin").contains("*"));
    }

    @Test
    void cors_configuracao_deveSerSomenteOrigensExatas() {
        CorsConfiguration configuracao =
                corsConfigurationSource.getCorsConfiguration(new MockHttpServletRequest());

        assertNotNull(configuracao);
        assertEquals(List.of(ORIGEM_PERMITIDA), configuracao.getAllowedOrigins());
        assertTrue(configuracao.getAllowedOriginPatterns() == null
                || configuracao.getAllowedOriginPatterns().isEmpty());
        assertFalse(configuracao.getAllowCredentials());
        assertFalse(configuracao.getAllowedOrigins().stream().anyMatch(origem -> origem.contains("*")));
    }

    @Test
    void headers_devePublicarPoliticaDeSeguranca() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy", "strict-origin-when-cross-origin"))
                .andExpect(header().string("Cache-Control", "no-cache, no-store, max-age=0, must-revalidate"))
                .andExpect(header().doesNotExist("Strict-Transport-Security"));
    }

    @Test
    void hstsDesligado_naoDeveAparecerMesmoEmHttps() throws Exception {
        mockMvc.perform(get("/materias/usuario/1").secure(true))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Strict-Transport-Security"));
    }

    @Test
    void authPublicas_devemResponderSemToken() throws Exception {
        MvcResult resultado = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().is4xxClientError())
                .andReturn();

        assertNotEquals(401, resultado.getResponse().getStatus(),
                "Rota pública não pode exigir autenticação");
    }

    @Test
    void rotasPrivadas_devemExigirAutenticacao() throws Exception {
        mockMvc.perform(get("/auth/validate")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/auth/logout")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/materias/usuario/1")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/admin/usuarios/1/revogar-sessoes")).andExpect(status().isUnauthorized());
    }

    @Test
    void rotaAdmin_comTokenComum_deveRetornar403() throws Exception {
        Login login = registrarELogar();

        mockMvc.perform(post("/admin/usuarios/{id}/revogar-sessoes", login.idUsuario())
                        .header("Authorization", "Bearer " + login.token()))
                .andExpect(status().isForbidden());
    }

    @Test
    void tokensInvalidos_devemRetornar401SemExporConteudo() throws Exception {
        String[] invalidos = {
                "token-invalido",
                tokenAssinado(CHAVE_TESTE, Instant.now().minusSeconds(60)),
                tokenAssinado(CHAVE_ERRADA, Instant.now().plusSeconds(600)),
                tokenSemAssinatura()
        };

        for (String token : invalidos) {
            MvcResult resultado = mockMvc.perform(get("/materias/usuario/1")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.status").value(401))
                    .andReturn();

            String corpo = resultado.getResponse().getContentAsString();
            assertFalse(corpo.contains(token), "O token não pode ser devolvido na resposta");
            assertFalse(corpo.contains("com.eranitor"));
            assertFalse(corpo.contains("java."));
            assertFalse(corpo.contains("JWTVerification"));
        }
    }

    @Test
    void errosDeFormato_naoDevemExporDetalhesInternos() throws Exception {
        MvcResult resultado = mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"email\": "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andReturn();

        String corpo = resultado.getResponse().getContentAsString().toUpperCase();
        assertFalse(corpo.contains("COM.ERANITOR"));
        assertFalse(corpo.contains("JAVA."));
        assertFalse(corpo.contains("EXCEPTION"));
        assertFalse(corpo.contains("SELECT "));
    }

    private Login registrarELogar() throws Exception {
        String email = "p4-" + UUID.randomUUID() + "@eranitor.test";

        mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "%s",
                                  "confirmPassword": "%s",
                                  "nome": "Usuário P4",
                                  "instituicao": "ETEC",
                                  "serie": "3º ano"
                                }
                                """.formatted(email, SENHA, SENHA)))
                .andExpect(status().isCreated());

        MvcResult login = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "%s"}
                                """.formatted(email, SENHA)))
                .andExpect(status().isOk())
                .andReturn();

        String corpo = login.getResponse().getContentAsString();
        return new Login(
                JsonPath.read(corpo, "$.token"),
                ((Number) JsonPath.read(corpo, "$.usuario.idUsuario")).longValue());
    }

    private static String tokenAssinado(byte[] chave, Instant expiracao) {
        return JWT.create()
                .withIssuer(TokenService.ISSUER)
                .withSubject("1")
                .withClaim("tipo", "acesso")
                .withClaim("ver", 0L)
                .withClaim("epoch", 0L)
                .withKeyId("k1")
                .withIssuedAt(Instant.now().minusSeconds(10))
                .withExpiresAt(expiracao)
                .sign(Algorithm.HMAC256(chave));
    }

    private static String tokenSemAssinatura() {
        return JWT.create()
                .withIssuer(TokenService.ISSUER)
                .withSubject("1")
                .withClaim("tipo", "acesso")
                .withClaim("ver", 0L)
                .withClaim("epoch", 0L)
                .withExpiresAt(Instant.now().plusSeconds(600))
                .sign(Algorithm.none());
    }

    private record Login(String token, Long idUsuario) {
    }
}
