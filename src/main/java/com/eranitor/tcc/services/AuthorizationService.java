package com.eranitor.tcc.services;

import com.eranitor.tcc.dto.AuthenticationDTO;
import com.eranitor.tcc.dto.LoginResponseDTO;
import com.eranitor.tcc.dto.RegisterDTO;
import com.eranitor.tcc.entity.Usuario;
import com.eranitor.tcc.enums.UsuarioRole;
import com.eranitor.tcc.infra.observability.AuthMetrics;
import com.eranitor.tcc.infra.security.RateLimiter;
import com.eranitor.tcc.infra.security.TokenService;
import com.eranitor.tcc.infra.security.TokenService.TokenClaims;
import com.eranitor.tcc.mapper.UsuarioMapper;
import com.eranitor.tcc.repository.UsuarioRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Objects;

@Service
public class AuthorizationService {

    @Autowired
    private UsuarioRepository repository;

    @Autowired
    private AuthenticationManager authenticationManager;

    @Autowired
    private TokenService tokenService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private UsuarioMapper usuarioMapper;

    @Autowired
    private UsuarioService usuarioService;

    @Autowired
    private RateLimiter rateLimiter;

    @Autowired
    private IdentidadeEmailLegacyService identidades;

    @Value("${api.security.rate-limit.enabled:true}")
    private boolean rateLimitHabilitado;

    @Value("${api.security.rate-limit.conta-login-falhas:5}")
    private int limiteFalhasPorConta;

    @Value("${api.security.rate-limit.conta-cadastro:3}")
    private int limiteCadastrosPorConta;

    @Value("${api.security.rate-limit.window-seconds:300}")
    private long windowSeconds;

    public LoginResponseDTO login(AuthenticationDTO data) {

        return AuthMetrics.timed("login.total", () -> {

            String chaveConta = chaveLogin(data.email());
            if (rateLimitHabilitado) {
                // Antes do BCrypt: falhas anteriores bloqueiam a tentativa atual.
                rateLimiter.verificar(chaveConta, limiteFalhasPorConta);
            }

            try {
                Authentication authentication =
                        AuthMetrics.timed("login.authenticate", () ->
                                authenticationManager.authenticate(
                                        new UsernamePasswordAuthenticationToken(
                                                data.email(),
                                                data.password()
                                        )
                                )
                        );

                if (rateLimitHabilitado) {
                    rateLimiter.resetar(chaveConta);
                }

                Usuario usuario = (Usuario) authentication.getPrincipal();

                String token = tokenService.generateToken(usuario);

                return new LoginResponseDTO(
                        token,
                        tokenService.generateRefreshToken(usuario),
                        AuthMetrics.timed("login.mapResponse", () -> usuarioMapper.toResponseDTO(usuario))
                );
            } catch (BadCredentialsException exception) {
                if (rateLimitHabilitado) {
                    rateLimiter.incrementar(chaveConta, janela());
                }
                throw exception;
            }
        });
    }

    /** Cadastra e já devolve a sessão autenticada, sem exigir um login separado. */
    public LoginResponseDTO register(RegisterDTO data) {

        return AuthMetrics.timed("register.total", () -> {

            if (rateLimitHabilitado) {
                // Conta por email normalizado antes do BCrypt, complementando o limite por IP.
                rateLimiter.consumir(chaveCadastro(data.email()), limiteCadastrosPorConta, janela());
            }

            AuthMetrics.run("register.existsByEmail", () -> validateEmailUnique(data.email()));

            if(!data.password().equals(data.confirmPassword())) {
                throw new IllegalArgumentException("As senhas não coincidem!");
            }

            Usuario usuario = AuthMetrics.timed("register.mapEntity", () -> usuarioMapper.toEntity(data));

            // O custo do BCrypt permanece o mesmo; a medição está no PasswordEncoder.
            usuario.setPassword(passwordEncoder.encode(data.password()));

            usuario.setRole(UsuarioRole.USER);
            usuario.setCriadoEm(LocalDateTime.now());

            Usuario salvo = AuthMetrics.timed("register.insert", () -> repository.save(usuario));

            return new LoginResponseDTO(
                    tokenService.generateToken(salvo),
                    tokenService.generateRefreshToken(salvo),
                    AuthMetrics.timed("register.mapResponse", () -> usuarioMapper.toResponseDTO(salvo))
            );
        });
    }

    public void validateToken(String authHeader) {

        if (authHeader == null ||
                !authHeader.startsWith("Bearer ")) {

            throw new RuntimeException(
                    "Token inválido"
            );
        }
    }

    @Transactional
    public LoginResponseDTO refreshToken(String authHeader) {

        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            throw new RuntimeException("Token não fornecido");
        }

        TokenClaims claims = tokenService.validateRefreshToken(authHeader.substring(7));

        if (claims == null) {
            throw new RuntimeException("Token inválido ou expirado");
        }

        Long usuarioId = claims.usuarioId();
        if (usuarioId == null) {
            usuarioId = identidades.resolver(claims.emailLegado())
                    .orElseThrow(() -> new RuntimeException("Token inválido ou expirado"));
        }

        Usuario usuario = repository.findById(usuarioId)
                .orElseThrow(() -> new RuntimeException("Usuário não encontrado"));

        if (!Objects.equals(claims.versao(), usuario.getCredentialVersion())) {
            throw new RuntimeException("Token inválido ou expirado");
        }

        Long geracaoAtual = usuario.getRefreshGeneration();
        if (!Objects.equals(claims.geracao(), geracaoAtual)) {
            // Refresh antigo/trocar de dono: sinal de reutilização. Revoga a conta.
            usuarioService.revogarSessoes(usuario.getIdUsuario());
            throw new RuntimeException("Token inválido ou expirado");
        }

        Long novaGeracao = geracaoAtual + 1;
        int atualizados = repository.rotacionarGeracao(
                usuario.getIdUsuario(), geracaoAtual, novaGeracao);

        if (atualizados != 1) {
            usuarioService.revogarSessoes(usuario.getIdUsuario());
            throw new RuntimeException("Token inválido ou expirado");
        }

        usuario.setRefreshGeneration(novaGeracao);

        return new LoginResponseDTO(
                tokenService.generateToken(usuario),
                tokenService.generateRefreshToken(usuario),
                usuarioMapper.toResponseDTO(usuario)
        );
    }

    /** Política adotada: logout revoga todas as sessões do usuário autenticado. */
    public void logout() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        if (authentication != null && authentication.getPrincipal() instanceof Usuario usuario) {
            usuarioService.revogarSessoes(usuario.getIdUsuario());
        }

        SecurityContextHolder.clearContext();
    }

    private void validateEmailUnique(String email) {
        if (repository.existsByEmail(email)) {
            throw new IllegalArgumentException("Email já cadastrado!");
        }
    }

    private String chaveLogin(String email) {
        return "conta-login:" + normalizar(email);
    }

    private String chaveCadastro(String email) {
        return "cadastro:" + normalizar(email);
    }

    private Duration janela() {
        return Duration.ofSeconds(windowSeconds);
    }

    private static String normalizar(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }
}