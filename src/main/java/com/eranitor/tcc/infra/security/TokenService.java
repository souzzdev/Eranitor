package com.eranitor.tcc.infra.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTCreator;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.eranitor.tcc.entity.Usuario;
import com.eranitor.tcc.infra.observability.AuthMetrics;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;

/**
 * Emissão e validação de JWTs de acesso e de renovação.
 *
 * <p>O subject é sempre o id do usuário — nunca o email. Além disso, todo token
 * carrega {@code tipo} (acesso/refresh), {@code ver} (versão de credencial) e
 * {@code epoch} (época global). Refresh tokens também carregam {@code gen}.
 * Tokens sem essas claims são rejeitados.</p>
 *
 * <p>Por compatibilidade controlada, tokens antigos com subject email só são
 * interpretados quando a ponte legada estiver explicitamente habilitada e
 * dentro do prazo configurado. Nesse caso o email é apenas uma chave de
 * consulta a um snapshot imutável email -> id; ele nunca autentica por si.</p>
 */
@Service
public class TokenService {

    public static final String ISSUER = "Eranitor";

    private static final String CLAIM_TIPO = "tipo";
    private static final String CLAIM_VERSAO = "ver";
    private static final String CLAIM_GERACAO = "gen";
    private static final String CLAIM_EPOCA = "epoch";
    private static final String TIPO_ACESSO = "acesso";
    private static final String TIPO_REFRESH = "refresh";

    /**
     * {@code usuarioId} é a identidade canônica. {@code emailLegado} só é
     * preenchido para tokens antigos aceitos pela ponte temporária.
     */
    public record TokenClaims(Long usuarioId, String tipo, Long versao,
                              Long geracao, String emailLegado) {
    }

    private final JwtKeyProvider keys;
    private final long expirationHours;
    private final long refreshExpirationDays;
    private final long epoch;
    private final boolean legacyEmailEnabled;
    private final Instant legacyEmailAllowedUntil;

    public TokenService(
            JwtKeyProvider keys,
            @Value("${api.security.token.expiration-hours:2}") long expirationHours,
            @Value("${api.security.refresh.expiration-days:30}") long refreshExpirationDays,
            @Value("${api.security.token.epoch:0}") long epoch,
            @Value("${api.security.token.legacy-email.enabled:false}") boolean legacyEmailEnabled,
            @Value("${api.security.token.legacy-email.allowed-until:}") String allowedUntil) {
        this.keys = keys;
        this.expirationHours = expirationHours;
        this.refreshExpirationDays = refreshExpirationDays;
        this.epoch = epoch;
        this.legacyEmailEnabled = legacyEmailEnabled;

        if (allowedUntil == null || allowedUntil.isBlank()) {
            this.legacyEmailAllowedUntil = null;
        } else {
            try {
                this.legacyEmailAllowedUntil = Instant.parse(allowedUntil.trim());
            } catch (RuntimeException exception) {
                throw new IllegalStateException(
                        "api.security.token.legacy-email.allowed-until em formato inválido");
            }
        }
    }

    public String generateToken(Usuario usuario) {
        return AuthMetrics.timed("jwt.generate.access", () ->
                gerarToken(usuario, TIPO_ACESSO, Duration.ofHours(expirationHours)));
    }

    public String generateRefreshToken(Usuario usuario) {
        return AuthMetrics.timed("jwt.generate.refresh", () ->
                gerarToken(usuario, TIPO_REFRESH, Duration.ofDays(refreshExpirationDays)));
    }

    private String gerarToken(Usuario usuario, String tipo, Duration validade) {
        if (usuario == null || usuario.getIdUsuario() == null) {
            throw new IllegalStateException("Não é possível emitir token sem id de usuário");
        }

        Instant agora = Instant.now();

        JWTCreator.Builder builder = JWT.create()
                .withIssuer(ISSUER)
                .withSubject(String.valueOf(usuario.getIdUsuario()))
                .withClaim(CLAIM_TIPO, tipo)
                .withClaim(CLAIM_VERSAO, usuario.getCredentialVersion())
                .withClaim(CLAIM_EPOCA, epoch)
                .withKeyId(keys.idAtual())
                .withIssuedAt(agora)
                .withExpiresAt(agora.plus(validade));

        if (TIPO_REFRESH.equals(tipo)) {
            builder.withClaim(CLAIM_GERACAO, usuario.getRefreshGeneration());
        }

        return builder.sign(keys.algoritmoAssinatura());
    }

    public TokenClaims validateAccessToken(String token) {
        try {
            return lerClaims(verificar(token), TIPO_ACESSO);
        } catch (JWTVerificationException exception) {
            return null;
        }
    }

    public TokenClaims validateRefreshToken(String token) {
        try {
            return lerClaims(verificar(token), TIPO_REFRESH);
        } catch (JWTVerificationException exception) {
            return null;
        }
    }

    private DecodedJWT verificar(String token) {
        JWTVerificationException ultimoErro = null;

        for (Algorithm algoritmo : keys.algoritmosVerificacao()) {
            try {
                return JWT.require(algoritmo)
                        .withIssuer(ISSUER)
                        .build()
                        .verify(token);
            } catch (JWTVerificationException exception) {
                ultimoErro = exception;
            }
        }

        throw ultimoErro == null
                ? new JWTVerificationException("Nenhuma chave de verificação configurada")
                : ultimoErro;
    }

    private TokenClaims lerClaims(DecodedJWT jwt, String tipoEsperado) {
        String tipo = jwt.getClaim(CLAIM_TIPO).asString();
        if (!tipoEsperado.equals(tipo)) {
            throw new JWTVerificationException("Tipo de token inesperado");
        }

        Long versao = jwt.getClaim(CLAIM_VERSAO).asLong();
        Long epoca = jwt.getClaim(CLAIM_EPOCA).asLong();
        if (versao == null || epoca == null) {
            throw new JWTVerificationException("Claims obrigatórias ausentes");
        }
        if (epoca.longValue() != epoch) {
            throw new JWTVerificationException("Época do token divergente");
        }

        String subject = jwt.getSubject();
        Long usuarioId = null;
        String emailLegado = null;

        if (subject != null && subject.matches("[0-9]+")) {
            try {
                usuarioId = Long.valueOf(subject);
            } catch (NumberFormatException exception) {
                throw new JWTVerificationException("Subject inválido");
            }
            if (usuarioId <= 0) {
                throw new JWTVerificationException("Subject inválido");
            }
        } else if (ponteLegadaAtiva()) {
            if (subject == null || subject.isBlank()) {
                throw new JWTVerificationException("Subject ausente");
            }
            emailLegado = subject;
        } else {
            throw new JWTVerificationException("Subject sem identidade estável");
        }

        Long geracao = null;
        if (TIPO_REFRESH.equals(tipoEsperado)) {
            geracao = jwt.getClaim(CLAIM_GERACAO).asLong();
            if (geracao == null) {
                throw new JWTVerificationException("Geração de refresh ausente");
            }
        }

        return new TokenClaims(usuarioId, tipo, versao, geracao, emailLegado);
    }

    private boolean ponteLegadaAtiva() {
        return legacyEmailEnabled
                && legacyEmailAllowedUntil != null
                && legacyEmailAllowedUntil.isAfter(Instant.now());
    }
}
