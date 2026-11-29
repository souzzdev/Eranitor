package com.eranitor.tcc.integration;

import com.auth0.jwt.JWT;
import com.eranitor.tcc.entity.Usuario;
import com.eranitor.tcc.enums.UsuarioRole;
import com.eranitor.tcc.infra.security.JwtKeyProvider;
import com.eranitor.tcc.infra.security.TokenService;
import com.eranitor.tcc.repository.UsuarioRepository;
import com.eranitor.tcc.services.IdentidadeEmailLegacyService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Contexto isolado com a ponte legada habilitada até uma data fictícia futura.
 * Nenhuma credencial real é usada.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:p2legacy;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "api.security.token.legacy-email.enabled=true",
        "api.security.token.legacy-email.allowed-until=2099-01-01T00:00:00Z"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class IdentidadeLegacyIntegrationTest {

    private static final String SENHA = "Senha@123";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UsuarioRepository repository;

    @Autowired
    private TokenService tokenService;

    @Autowired
    private JwtKeyProvider keys;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private IdentidadeEmailLegacyService identidades;

    @Test
    void tokenLegadoDeveAutenticarApenasODonoDoSnapshot() throws Exception {
        Usuario usuario = criarUsuario("legado-" + UUID.randomUUID() + "@eranitor.test");
        identidades.registrar(usuario.getEmail(), usuario.getIdUsuario());

        deveRetornar(tokenLegado(usuario), 200);
    }

    @Test
    void emailReutilizadoNaoDeveTransferirTokenLegado() throws Exception {
        String emailAntigo = "reuso-legado-" + UUID.randomUUID() + "@eranitor.test";
        Usuario usuarioA = criarUsuario(emailAntigo);
        identidades.registrar(usuarioA.getEmail(), usuarioA.getIdUsuario());
        String tokenLegadoDeA = tokenLegado(usuarioA);

        String novoEmail = "nova-" + UUID.randomUUID() + "@eranitor.test";
        mockMvc.perform(post("/usuarios/email")
                        .param("emailAtual", emailAntigo)
                        .header("Authorization", "Bearer " + tokenLegadoDeA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"novoEmail":"%s","senhaAtual":"%s"}
                                """.formatted(novoEmail, SENHA)))
                .andExpect(status().isNoContent());

        Usuario usuarioB = criarUsuario(emailAntigo);
        // Tentativa de sobrescrever o snapshot: não pode transferir a identidade.
        identidades.registrar(usuarioB.getEmail(), usuarioB.getIdUsuario());

        assertEquals(usuarioA.getIdUsuario(), identidades.resolver(emailAntigo).orElseThrow());
        deveRetornar(tokenLegadoDeA, 401);
        deveRetornar(tokenService.generateToken(usuarioB), 200);
    }

    private Usuario criarUsuario(String email) {
        Usuario usuario = new Usuario();
        usuario.setEmail(email);
        usuario.setPassword(passwordEncoder.encode(SENHA));
        usuario.setRole(UsuarioRole.USER);
        usuario.setNome("Usuário teste");
        return repository.save(usuario);
    }

    /** Token com subject email, assinado pela chave fictícia do perfil de teste. */
    private String tokenLegado(Usuario usuario) {
        Instant agora = Instant.now();

        return JWT.create()
                .withIssuer(TokenService.ISSUER)
                .withSubject(usuario.getEmail())
                .withClaim("tipo", "acesso")
                .withClaim("ver", usuario.getCredentialVersion())
                .withClaim("epoch", 0L)
                .withKeyId("k1")
                .withIssuedAt(agora.minusSeconds(10))
                .withExpiresAt(agora.plusSeconds(600))
                .sign(keys.algoritmoAssinatura());
    }

    private void deveRetornar(String token, int status) throws Exception {
        mockMvc.perform(get("/auth/validate").header("Authorization", "Bearer " + token))
                .andExpect(status().is(status));
    }
}
