package com.eranitor.tcc.integration;

import com.eranitor.tcc.entity.Usuario;
import com.eranitor.tcc.enums.UsuarioRole;
import com.eranitor.tcc.infra.security.RateLimiter;
import com.eranitor.tcc.repository.UsuarioRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Limites por conta: BCrypt não é alcançado depois que o contador estoura. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:p2ratelimitconta;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "api.security.rate-limit.window-seconds=1",
        "api.security.rate-limit.ip-login=100",
        "api.security.rate-limit.ip-register=100",
        "api.security.rate-limit.conta-login-falhas=2",
        "api.security.rate-limit.conta-cadastro=1"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RateLimitContaIntegrationTest {

    private static final String SENHA = "Senha@123";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UsuarioRepository repository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private RateLimiter rateLimiter;

    @BeforeEach
    void limparContadores() {
        rateLimiter.limpar();
    }

    @Test
    void excessoDeLoginsDaMesmaConta_deveRetornar429ComRetryAfter() throws Exception {
        String email = criarUsuario("login-" + UUID.randomUUID() + "@eranitor.test").getEmail();

        login(email, "SenhaErrada@123").andExpect(status().isUnauthorized());
        login(email, "SenhaErrada@123").andExpect(status().isUnauthorized());

        login(email, "SenhaErrada@123")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.message").value("Muitas tentativas. Tente novamente em instantes."));

        // Nem a senha correta bypassa o limite enquanto a janela está ativa.
        login(email, SENHA).andExpect(status().isTooManyRequests());
    }

    @Test
    void loginBemSucedido_deveZerarAsFalhasAnteriores() throws Exception {
        String email = criarUsuario("sucesso-" + UUID.randomUUID() + "@eranitor.test").getEmail();

        login(email, "SenhaErrada@123").andExpect(status().isUnauthorized());
        login(email, SENHA).andExpect(status().isOk());
        login(email, "SenhaErrada@123").andExpect(status().isUnauthorized());
        login(email, SENHA).andExpect(status().isOk());
    }

    @Test
    void contadorDeLogins_deveExpirarAposAJanela() throws Exception {
        String email = criarUsuario("expira-" + UUID.randomUUID() + "@eranitor.test").getEmail();

        login(email, "SenhaErrada@123").andExpect(status().isUnauthorized());
        login(email, "SenhaErrada@123").andExpect(status().isUnauthorized());
        login(email, SENHA).andExpect(status().isTooManyRequests());

        Thread.sleep(1_100);

        login(email, SENHA).andExpect(status().isOk());
    }

    @Test
    void excessoDeCadastrosDaMesmaConta_deveRetornar429MesmoComEmailEmCasesDiferentes() throws Exception {
        String email = "cadastro-" + UUID.randomUUID() + "@eranitor.test";

        cadastro(email).andExpect(status().isCreated());
        cadastro(email.toUpperCase(java.util.Locale.ROOT))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
    }

    private Usuario criarUsuario(String email) {
        Usuario usuario = new Usuario();
        usuario.setEmail(email);
        usuario.setPassword(passwordEncoder.encode(SENHA));
        usuario.setRole(UsuarioRole.USER);
        usuario.setNome("Usuário teste");
        return repository.save(usuario);
    }

    private ResultActions login(String email, String senha) throws Exception {
        return mockMvc.perform(post("/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email":"%s","password":"%s"}
                        """.formatted(email, senha)));
    }

    private ResultActions cadastro(String email) throws Exception {
        return mockMvc.perform(post("/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                          "email": "%s",
                          "password": "%s",
                          "confirmPassword": "%s",
                          "nome": "Usuario Teste",
                          "instituicao": "ETEC",
                          "serie": "3o ano"
                        }
                        """.formatted(email, SENHA, SENHA)));
    }
}
