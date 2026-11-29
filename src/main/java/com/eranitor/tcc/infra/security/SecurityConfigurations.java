package com.eranitor.tcc.infra.security;

import com.eranitor.tcc.repository.UsuarioRepository;
import com.eranitor.tcc.services.IdentidadeEmailLegacyService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import com.eranitor.tcc.infra.observability.TimedPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import com.eranitor.tcc.services.UsuarioDetailsService;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import tools.jackson.databind.ObjectMapper;

import java.util.Arrays;
import java.util.List;

@Configuration
@EnableWebSecurity
public class SecurityConfigurations {

    @Bean
    public SecurityFilter securityFilter(
            TokenService tokenService,
            UsuarioRepository usuarioRepository,
            IdentidadeEmailLegacyService identidades,
            ObjectMapper objectMapper) {
        return new SecurityFilter(tokenService, usuarioRepository, identidades, objectMapper);
    }

    @Bean
    public IdempotencyStore idempotencyStore(
            @Value("${api.security.idempotencia.ttl-seconds:300}") long ttlSeconds) {
        return new IdempotencyStore(ttlSeconds);
    }

    @Bean
    public AuthRateLimitFilter authRateLimitFilter(
            RateLimiter rateLimiter,
            ObjectMapper objectMapper,
            @Value("${api.security.rate-limit.enabled:true}") boolean habilitado,
            @Value("${api.security.rate-limit.ip-login:20}") int limiteLoginPorIp,
            @Value("${api.security.rate-limit.ip-register:5}") int limiteCadastroPorIp,
            @Value("${api.security.rate-limit.window-seconds:300}") long windowSeconds,
            @Value("${api.security.rate-limit.trusted-proxy-count:0}") int proxiesConfiaveis) {
        return new AuthRateLimitFilter(
                rateLimiter, objectMapper, habilitado, limiteLoginPorIp,
                limiteCadastroPorIp, windowSeconds, proxiesConfiaveis);
    }

    // P4: origens vazias por padrão (fail closed). O domínio de produção
    // precisa ser informado explicitamente no Render; nada é inventado aqui.
    @Value("${cors.allowed-origins:}")
    private String allowedOrigins;

    @Value("${cors.allowed-origin-patterns:}")
    private String allowedOriginPatterns;

    @Value("${api.security.docs.public:false}")
    private boolean docsPublicas;

    @Value("${api.security.headers.hsts.enabled:false}")
    private boolean hstsHabilitado;

    @Bean
    public SecurityFilterChain securityFilterChain (
            HttpSecurity httpSecurity,
            SecurityFilter securityFilter,
            AuthRateLimitFilter authRateLimitFilter,
            IdempotencyStore idempotencyStore,
            RestAuthenticationEntryPoint restAuthenticationEntryPoint,
            RestAccessDeniedHandler restAccessDeniedHandler) {
        // Não expor como @Bean: isso registraria o filtro duas vezes (servlet +
        // cadeia de segurança) e a segunda execução não veria o principal.
        IdempotencyFilter idempotencyFilter = new IdempotencyFilter(idempotencyStore);
        return httpSecurity
                .cors(Customizer.withDefaults())
                // API stateless com JWT no header: CSRF não se aplica.
                // Mantê-lo ativo bloqueia todo POST/PUT/DELETE fora de /auth/**.
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // Defaults já cobrem nosniff, DENY e Cache-Control; explicitamos
                // para tornar a política auditável e adicionamos Referrer-Policy.
                .headers(headers -> {
                    headers.contentTypeOptions(Customizer.withDefaults())
                            .cacheControl(Customizer.withDefaults())
                            .frameOptions(frame -> frame.deny())
                            .referrerPolicy(referrer -> referrer.policy(
                                    ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN));
                    // HSTS só quando o ambiente estiver atrás de HTTPS de verdade.
                    // Sem preload e sem includeSubDomains: nenhum subdomínio foi
                    // confirmado como HTTPS/necessário nesta auditoria.
                    if (hstsHabilitado) {
                        headers.httpStrictTransportSecurity(hsts -> hsts
                                .maxAgeInSeconds(31_536_000)
                                .includeSubDomains(false)
                                .preload(false));
                    } else {
                        headers.httpStrictTransportSecurity(HeadersConfigurer.HstsConfig::disable);
                    }
                })
                .exceptionHandling(exception -> exception
                        .authenticationEntryPoint(restAuthenticationEntryPoint)
                        .accessDeniedHandler(restAccessDeniedHandler)
                )
                .authorizeHttpRequests(authorize -> {
                    authorize
                            .requestMatchers(HttpMethod.POST, "/auth/login").permitAll()
                            .requestMatchers(HttpMethod.POST, "/auth/register").permitAll()
                            .requestMatchers(HttpMethod.POST, "/auth/refresh").permitAll()

                            // Sem isso, um erro interno é encaminhado para /error,
                            // que exige autenticação, e o cliente recebe 401 no lugar
                            // do 500/503 com a causa.
                            .requestMatchers("/error").permitAll();

                    // Swagger não é contract da API: desligado por padrão e,
                    // quando ligado, nunca público em produção sem opt-in explícito.
                    String[] documentacao = {"/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html"};
                    if (docsPublicas) {
                        authorize.requestMatchers(documentacao).permitAll();
                    } else {
                        authorize.requestMatchers(documentacao).denyAll();
                    }

                    authorize.requestMatchers("/admin/**").hasRole("ADMIN")
                            .anyRequest().authenticated();
                })
                // Registra o filtro JWT em uma posição conhecida do Spring Security.
                .addFilterBefore(securityFilter, UsernamePasswordAuthenticationFilter.class)
                // Depois do JWT: a chave de idempotência é isolada pela conta autenticada.
                .addFilterAfter(idempotencyFilter, SecurityFilter.class)
                // Antes do JWT e do controller: nenhum BCrypt é executado quando o IP estoura o limite.
                .addFilterBefore(authRateLimitFilter, SecurityFilter.class)
                .build();
    }

    @Bean
    public AuthenticationManager authenticationManager(UsuarioDetailsService usuarioDetailsService, PasswordEncoder passwordEncoder) {

        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(usuarioDetailsService);

        provider.setPasswordEncoder(passwordEncoder);

        return new ProviderManager(provider);
    }

    @Bean
    public PasswordEncoder passwordEncoder () {
        // BCrypt strength 10 inalterado: apenas instrumentação de duração.
        return new TimedPasswordEncoder(new BCryptPasswordEncoder());
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();

        configuration.setAllowedOrigins(origens(allowedOrigins));
        configuration.setAllowedOriginPatterns(origens(allowedOriginPatterns));
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key"));
        configuration.setExposedHeaders(List.of("Retry-After"));
        // Autenticação é por Bearer token; a API não usa cookies/sessão no browser.
        configuration.setAllowCredentials(false);
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);

        return source;
    }

    /** Lista configurável sem aceitar entradas vazias (que virariam origem ""). */
    private static List<String> origens(String configuracao) {
        if (configuracao == null || configuracao.isBlank()) {
            return List.of();
        }
        return Arrays.stream(configuracao.split(","))
                .map(String::trim)
                .filter(origem -> !origem.isBlank())
                .toList();
    }
}
