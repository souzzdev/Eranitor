package com.eranitor.tcc.infra.security;

import com.eranitor.tcc.dto.ErrorResponseDTO;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;

/**
 * Limite por IP em {@code /auth/login} e {@code /auth/register}.
 *
 * <p>Executa antes do filtro de JWT e do controller, portanto antes de qualquer
 * BCrypt. {@code X-Forwarded-For} é ignorado por padrão; só é usado quando o
 * número de proxies confiáveis é configurado explicitamente.</p>
 *
 * <p>Registrado apenas na cadeia do Spring Security (ver SecurityConfigurations).</p>
 */
public class AuthRateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(AuthRateLimitFilter.class);

    private final RateLimiter rateLimiter;
    private final ObjectMapper objectMapper;
    private final boolean habilitado;
    private final int limiteLoginPorIp;
    private final int limiteCadastroPorIp;
    private final Duration janela;
    private final int proxiesConfiaveis;

    public AuthRateLimitFilter(
            RateLimiter rateLimiter,
            ObjectMapper objectMapper,
            @Value("${api.security.rate-limit.enabled:true}") boolean habilitado,
            @Value("${api.security.rate-limit.ip-login:20}") int limiteLoginPorIp,
            @Value("${api.security.rate-limit.ip-register:5}") int limiteCadastroPorIp,
            @Value("${api.security.rate-limit.window-seconds:300}") long windowSeconds,
            @Value("${api.security.rate-limit.trusted-proxy-count:0}") int proxiesConfiaveis) {
        this.rateLimiter = rateLimiter;
        this.objectMapper = objectMapper;
        this.habilitado = habilitado;
        this.limiteLoginPorIp = limiteLoginPorIp;
        this.limiteCadastroPorIp = limiteCadastroPorIp;
        this.janela = Duration.ofSeconds(windowSeconds);
        this.proxiesConfiaveis = Math.max(0, proxiesConfiaveis);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        String caminho = request.getRequestURI();
        if (request.getContextPath() != null && caminho.startsWith(request.getContextPath())) {
            caminho = caminho.substring(request.getContextPath().length());
        }
        boolean login = "POST".equalsIgnoreCase(request.getMethod()) && "/auth/login".equals(caminho);
        boolean cadastro = "POST".equalsIgnoreCase(request.getMethod()) && "/auth/register".equals(caminho);

        if (!habilitado || (!login && !cadastro)) {
            filterChain.doFilter(request, response);
            return;
        }

        String ip = resolverIp(request);
        String chave = "ip:" + ip + ":" + (login ? "login" : "register");
        int limite = login ? limiteLoginPorIp : limiteCadastroPorIp;

        try {
            rateLimiter.consumir(chave, limite, janela);
        } catch (RateLimitExceededException exception) {
            log.warn("rate_limit event=blocked rota={} limite={} retry_after={}",
                    caminho, limite, exception.getRetryAfterSeconds());
            responder429(response, exception);
            return;
        }

        filterChain.doFilter(request, response);
    }

    private String resolverIp(HttpServletRequest request) {
        String remoto = request.getRemoteAddr();

        if (proxiesConfiaveis == 0) {
            return remoto;
        }

        String encaminhado = request.getHeader("X-Forwarded-For");
        if (encaminhado == null || encaminhado.isBlank()) {
            return remoto;
        }

        String[] partes = encaminhado.split(",");
        if (partes.length <= proxiesConfiaveis) {
            return remoto;
        }

        String candidato = partes[partes.length - 1 - proxiesConfiaveis].trim();
        int zona = candidato.indexOf('%');
        if (zona >= 0) {
            candidato = candidato.substring(0, zona);
        }

        return ipValido(candidato) ? candidato : remoto;
    }

    private static boolean ipValido(String valor) {
        if (valor == null || valor.isBlank() || valor.length() > 45) {
            return false;
        }

        if (valor.indexOf(':') < 0) {
            String[] octetos = valor.split("\\.", -1);
            if (octetos.length != 4) {
                return false;
            }
            for (String octeto : octetos) {
                if (!octeto.matches("[0-9]{1,3}")) {
                    return false;
                }
                try {
                    int numero = Integer.parseInt(octeto);
                    if (numero < 0 || numero > 255) {
                        return false;
                    }
                } catch (NumberFormatException exception) {
                    return false;
                }
            }
            return true;
        }

        // Apenas notação numérica; nenhum nome DNS é resolvido.
        if (!valor.matches("[0-9a-fA-F:.]+")) {
            return false;
        }
        try {
            InetAddress.getByName(valor);
            return true;
        } catch (UnknownHostException exception) {
            return false;
        }
    }

    private void responder429(HttpServletResponse response,
                              RateLimitExceededException exception) throws IOException {
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.setHeader("Retry-After", String.valueOf(exception.getRetryAfterSeconds()));

        objectMapper.writeValue(response.getWriter(), new ErrorResponseDTO(
                HttpStatus.TOO_MANY_REQUESTS.value(),
                exception.getMessage()
        ));
    }
}
