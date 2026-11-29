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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Limite por IP com X-Forwarded-For interpretado apenas após proxy configurado. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:p2ratelimitip;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "api.security.rate-limit.window-seconds=60",
        "api.security.rate-limit.trusted-proxy-count=1",
        "api.security.rate-limit.ip-login=1",
        "api.security.rate-limit.ip-register=2",
        "api.security.rate-limit.conta-login-falhas=100",
        "api.security.rate-limit.conta-cadastro=100"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RateLimitIpIntegrationTest {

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
    void segundoLoginDoMesmoIp_deveRetornar429EOutroIpDeveContinuar() throws Exception {
        String email = criarUsuario("ip-login-" + UUID.randomUUID() + "@eranitor.test").getEmail();

        login(email, "203.0.113.10").andExpect(status().isUnauthorized());
        login(email, "203.0.113.10")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
        login(email, "203.0.113.11").andExpect(status().isUnauthorized());
    }

    @Test
    void terceiroCadastroDoMesmoIp_deveRetornar429EOutroIpDeveContinuar() throws Exception {
        String sufixo = UUID.randomUUID().toString();

        cadastro("ip-a-" + sufixo + "@eranitor.test", "203.0.113.20").andExpect(status().isCreated());
        cadastro("ip-b-" + sufixo + "@eranitor.test", "203.0.113.20").andExpect(status().isCreated());
        cadastro("ip-c-" + sufixo + "@eranitor.test", "203.0.113.20")
                .andExpect(status().isTooManyRequests());
        cadastro("ip-d-" + sufixo + "@eranitor.test", "203.0.113.21").andExpect(status().isCreated());
    }

    private Usuario criarUsuario(String email) {
        Usuario usuario = new Usuario();
        usuario.setEmail(email);
        usuario.setPassword(passwordEncoder.encode(SENHA));
        usuario.setRole(UsuarioRole.USER);
        usuario.setNome("Usuário teste");
        return repository.save(usuario);
    }

    private ResultActions login(String email, String ipCliente) throws Exception {
        return mockMvc.perform(post("/auth/login")
                .header("X-Forwarded-For", ipCliente + ", 10.0.0.1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email":"%s","password":"SenhaErrada@123"}
                        """.formatted(email)));
    }

    private ResultActions cadastro(String email, String ipCliente) throws Exception {
        return mockMvc.perform(post("/auth/register")
                .header("X-Forwarded-For", ipCliente + ", 10.0.0.1")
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
