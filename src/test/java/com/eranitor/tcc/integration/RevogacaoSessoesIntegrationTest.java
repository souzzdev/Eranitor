package com.eranitor.tcc.integration;

import com.eranitor.tcc.dto.AuthenticationDTO;
import com.eranitor.tcc.dto.LoginResponseDTO;
import com.eranitor.tcc.entity.Usuario;
import com.eranitor.tcc.enums.UsuarioRole;
import com.eranitor.tcc.infra.security.TokenService;
import com.eranitor.tcc.repository.UsuarioRepository;
import com.eranitor.tcc.services.AuthorizationService;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Contexto real, H2 em memória e chaves fictícias do perfil de teste. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RevogacaoSessoesIntegrationTest {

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
    private AuthorizationService authorizationService;

    @Test
    void alteracaoDeSenha_deveRejeitarTokenAntigoEPreservarOutrosUsuarios() throws Exception {
        Usuario alvo = criarUsuario("alvo", UsuarioRole.USER);
        Usuario outro = criarUsuario("outro", UsuarioRole.USER);
        String tokenAntigo = tokenService.generateToken(alvo);
        String tokenOutro = tokenService.generateToken(outro);

        mockMvc.perform(post("/usuarios/{id}/senha", alvo.getIdUsuario())
                        .header("Authorization", "Bearer " + tokenAntigo)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"senhaAtual":"Senha@123","novaSenha":"Nova@123","confirmarSenha":"Nova@123"}
                                """))
                .andExpect(status().isNoContent());

        deveRetornar(tokenAntigo, 401);
        deveRetornar(tokenOutro, 200);
        deveRetornar(tokenService.generateToken(repository.findById(alvo.getIdUsuario()).orElseThrow()), 200);
    }

    @Test
    void refreshReutilizado_deveSerRejeitadoERevogarAsSessoesDoUsuario() throws Exception {
        Usuario alvo = criarUsuario("alvo", UsuarioRole.USER);
        Usuario outro = criarUsuario("outro", UsuarioRole.USER);
        LoginResponseDTO primeiro = authorizationService.login(new AuthenticationDTO(alvo.getEmail(), SENHA));
        String tokenOutro = tokenService.generateToken(outro);

        LoginResponseDTO rotacionado =
                authorizationService.refreshToken("Bearer " + primeiro.refreshToken());

        deveRetornar(rotacionado.token(), 200);

        assertThrows(RuntimeException.class,
                () -> authorizationService.refreshToken("Bearer " + primeiro.refreshToken()));

        deveRetornar(rotacionado.token(), 401);
        deveRetornar(tokenOutro, 200);
        assertEquals(1L, repository.findById(alvo.getIdUsuario()).orElseThrow().getCredentialVersion());
    }

    @Test
    void logout_deveRevogarTodasAsSessoesDoUsuario() throws Exception {
        Usuario alvo = criarUsuario("alvo", UsuarioRole.USER);
        Usuario outro = criarUsuario("outro", UsuarioRole.USER);
        String tokenAlvo = tokenService.generateToken(alvo);
        String tokenOutro = tokenService.generateToken(outro);

        mockMvc.perform(post("/auth/logout").header("Authorization", "Bearer " + tokenAlvo))
                .andExpect(status().isNoContent());

        deveRetornar(tokenAlvo, 401);
        deveRetornar(tokenOutro, 200);
    }

    @Test
    void revogacaoAdministrativa_devePreservarOsDemaisUsuarios() throws Exception {
        Usuario admin = criarUsuario("admin", UsuarioRole.ADMIN);
        Usuario alvo = criarUsuario("alvo", UsuarioRole.USER);
        Usuario outro = criarUsuario("outro", UsuarioRole.USER);
        String tokenAdmin = tokenService.generateToken(admin);
        String tokenAlvo = tokenService.generateToken(alvo);
        String tokenOutro = tokenService.generateToken(outro);

        mockMvc.perform(post("/admin/usuarios/{id}/revogar-sessoes", alvo.getIdUsuario())
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isNoContent());

        deveRetornar(tokenAlvo, 401);
        deveRetornar(tokenOutro, 200);
        deveRetornar(tokenAdmin, 200);
    }

    private Usuario criarUsuario(String prefixo, UsuarioRole role) {
        Usuario usuario = new Usuario();
        usuario.setEmail(prefixo + "-" + UUID.randomUUID() + "@eranitor.test");
        usuario.setPassword(passwordEncoder.encode(SENHA));
        usuario.setRole(role);
        usuario.setNome("Usuário teste");
        return repository.save(usuario);
    }

    private void deveRetornar(String token, int status) throws Exception {
        mockMvc.perform(get("/auth/validate").header("Authorization", "Bearer " + token))
                .andExpect(status().is(status));
    }
}
