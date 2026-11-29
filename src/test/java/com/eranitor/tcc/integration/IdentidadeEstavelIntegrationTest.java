package com.eranitor.tcc.integration;

import com.auth0.jwt.JWT;
import com.eranitor.tcc.entity.Usuario;
import com.eranitor.tcc.enums.UsuarioRole;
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

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Identidade canônica = id; a ponte legada está desligada neste contexto. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class IdentidadeEstavelIntegrationTest {

    private static final String SENHA = "Senha@123";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UsuarioRepository repository;

    @Autowired
    private TokenService tokenService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private IdentidadeEmailLegacyService identidades;

    @Test
    void subjectDoTokenDeveSerOIDoUsuario() {
        Usuario usuario = criarUsuario("id-" + UUID.randomUUID() + "@eranitor.test");

        String token = tokenService.generateToken(usuario);

        assertEquals(String.valueOf(usuario.getIdUsuario()), JWT.decode(token).getSubject());
        assertEquals(usuario.getIdUsuario(), tokenService.validateAccessToken(token).usuarioId());
    }

    @Test
    void alteracaoDeEmailDeveRevogarTokenAntigoSemAlterarIdentidade() throws Exception {
        Usuario usuario = criarUsuario("troca-" + UUID.randomUUID() + "@eranitor.test");
        String tokenAntigo = tokenService.generateToken(usuario);
        String novoEmail = "nova-" + UUID.randomUUID() + "@eranitor.test";

        mockMvc.perform(post("/usuarios/email")
                        .param("emailAtual", usuario.getEmail())
                        .header("Authorization", "Bearer " + tokenAntigo)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"novoEmail":"%s","senhaAtual":"%s"}
                                """.formatted(novoEmail, SENHA)))
                .andExpect(status().isNoContent());

        deveRetornar(tokenAntigo, 401);

        Usuario atualizado = repository.findById(usuario.getIdUsuario()).orElseThrow();
        assertEquals(novoEmail, atualizado.getEmail());
        deveRetornar(tokenService.generateToken(atualizado), 200);
    }

    @Test
    void emailAntigoReutilizadoNaoDeveTransferirIdentidade() throws Exception {
        String emailAntigo = "reuso-" + UUID.randomUUID() + "@eranitor.test";
        Usuario usuarioA = criarUsuario(emailAntigo);
        identidades.registrar(usuarioA.getEmail(), usuarioA.getIdUsuario());

        String tokenAntigoDeA = tokenService.generateToken(usuarioA);

        mockMvc.perform(post("/usuarios/email")
                        .param("emailAtual", emailAntigo)
                        .header("Authorization", "Bearer " + tokenAntigoDeA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"novoEmail":"%s","senhaAtual":"%s"}
                                """.formatted("nova-" + UUID.randomUUID() + "@eranitor.test", SENHA)))
                .andExpect(status().isNoContent());

        Usuario usuarioB = criarUsuario(emailAntigo);
        String tokenDeB = tokenService.generateToken(usuarioB);

        deveRetornar(tokenAntigoDeA, 401);
        deveRetornar(tokenDeB, 200);
        assertEquals(usuarioA.getIdUsuario(),
                tokenService.validateAccessToken(tokenAntigoDeA).usuarioId(),
                "O token antigo continua ligado ao id original, nunca ao novo dono do email");
    }

    private Usuario criarUsuario(String email) {
        Usuario usuario = new Usuario();
        usuario.setEmail(email);
        usuario.setPassword(passwordEncoder.encode(SENHA));
        usuario.setRole(UsuarioRole.USER);
        usuario.setNome("Usuário teste");
        return repository.save(usuario);
    }

    private void deveRetornar(String token, int status) throws Exception {
        mockMvc.perform(get("/auth/validate").header("Authorization", "Bearer " + token))
                .andExpect(status().is(status));
    }
}
