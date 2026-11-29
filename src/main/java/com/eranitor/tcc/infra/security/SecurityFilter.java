package com.eranitor.tcc.infra.security;

import com.eranitor.tcc.dto.ErrorResponseDTO;
import com.eranitor.tcc.entity.Usuario;
import com.eranitor.tcc.repository.UsuarioRepository;
import com.eranitor.tcc.services.IdentidadeEmailLegacyService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.Optional;

/**
 * Registrado apenas na cadeia do Spring Security (ver SecurityConfigurations).
 * Não deve virar filtro solto do servlet: ele precisa executar depois de
 * SecurityContextHolderFilter, que prepara/limpa o contexto de segurança.
 */
public class SecurityFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(SecurityFilter.class);

    private final TokenService tokenService;
    private final UsuarioRepository repository;
    private final IdentidadeEmailLegacyService identidades;
    private final ObjectMapper objectMapper;

    public SecurityFilter(
            TokenService tokenService,
            UsuarioRepository repository,
            IdentidadeEmailLegacyService identidades,
            ObjectMapper objectMapper) {
        this.tokenService = tokenService;
        this.repository = repository;
        this.identidades = identidades;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        String token = recoveryToken(request);

        if (token != null) {

            TokenService.TokenClaims claims = tokenService.validateAccessToken(token);

            if (claims != null) {

                Long usuarioId = claims.usuarioId();

                if (usuarioId == null) {
                    try {
                        usuarioId = identidades.resolver(claims.emailLegado()).orElse(null);
                    } catch (RuntimeException e) {
                        log.error("Falha ao resolver identidade legada: {}", e.getMessage(), e);
                        responderIndisponivel(response);
                        return;
                    }
                }

                if (usuarioId != null) {
                    Optional<Usuario> usuario;

                    try {
                        usuario = repository.findById(usuarioId);
                    } catch (RuntimeException e) {
                        // Sem banco não dá para resolver o dono do token. Isso é
                        // indisponibilidade do serviço, não credencial inválida:
                        // responder 503 evita transformar queda de banco em 401.
                        log.error(
                                "Falha ao carregar o usuário do token (id={}): {}",
                                usuarioId,
                                e.getMessage(),
                                e
                        );

                        responderIndisponivel(response);
                        return;
                    }

                    usuario.filter(u -> claims.versao().equals(u.getCredentialVersion()))
                            .ifPresent(this::autenticar);
                }
            }
        }

        filterChain.doFilter(request, response);
    }

    private void autenticar(Usuario usuario) {
        var authentication = new UsernamePasswordAuthenticationToken(
                usuario,
                null,
                usuario.getAuthorities()
        );

        SecurityContextHolder
                .getContext()
                .setAuthentication(authentication);
    }

    private void responderIndisponivel(HttpServletResponse response) throws IOException {
        response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.setHeader("Retry-After", "5");

        objectMapper.writeValue(response.getWriter(), new ErrorResponseDTO(
                HttpStatus.SERVICE_UNAVAILABLE.value(),
                "Serviço indisponível no momento. Tente novamente em instantes."
        ));
    }

    private String recoveryToken(HttpServletRequest request) {
        var authHeader = request.getHeader("Authorization");

        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return null;
        }

        return authHeader.substring(7);
    }
}
