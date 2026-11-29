package com.eranitor.tcc.infra.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTCreator;
import com.auth0.jwt.algorithms.Algorithm;
import com.eranitor.tcc.entity.Usuario;
import com.eranitor.tcc.infra.security.TokenService.TokenClaims;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Chaves e usuários fictícios; nenhum ambiente externo é contatado. */
class TokenServiceSegurancaTest {

    private static final String CHAVE_FORTE = base64("abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUV");
    private static final String CHAVE_OUTRA = base64("ZYXWVUTSRQPONMLKJIHGFEDCBAzyxwvutsrqponmlkjihgfedcba");
    private static final String EMAIL_LEGADO = "alvo@eranitor.test";
    private static final String PRAZO_FUTURO = Instant.now().plusSeconds(3600).toString();
    private static final String PRAZO_PASSADO = Instant.now().minusSeconds(3600).toString();

    @Test
    void tokenValido_deveTerIdComoSubject() {
        TokenService service = servico(CHAVE_FORTE, "", 0);
        String token = service.generateToken(usuario());

        TokenClaims claims = service.validateAccessToken(token);

        assertNotNull(claims);
        assertEquals(42L, claims.usuarioId());
        assertEquals(0L, claims.versao());
        assertEquals("acesso", claims.tipo());
        assertNull(claims.emailLegado());
        assertEquals("42", JWT.decode(token).getSubject(), "O subject do JWT deve ser o id");
    }

    @Test
    void tokenExpirado_deveSerRejeitado() {
        TokenService service = new TokenService(
                new JwtKeyProvider(CHAVE_FORTE, ""), -1, 30, 0, false, null);

        assertNull(service.validateAccessToken(service.generateToken(usuario())));
    }

    @Test
    void tokenAssinadoComOutraChave_deveSerRejeitado() {
        TokenService service = servico(CHAVE_FORTE, "", 0);
        String tokenAlheio = tokenAssinadoPor(CHAVE_OUTRA, "42", 0L, 0L,
                Instant.now().plusSeconds(600), true);

        assertNull(service.validateAccessToken(tokenAlheio));
    }

    @Test
    void refreshToken_naoDeveServirComoTokenDeAcesso() {
        TokenService service = servico(CHAVE_FORTE, "", 0);
        String refresh = service.generateRefreshToken(usuario());

        assertNull(service.validateAccessToken(refresh));
        assertNotNull(service.validateRefreshToken(refresh));
    }

    @Test
    void tokenDeAcesso_naoDeveServirParaRenovacao() {
        TokenService service = servico(CHAVE_FORTE, "", 0);

        assertNull(service.validateRefreshToken(service.generateToken(usuario())));
    }

    @Test
    void tokenSemVersaoOuEpoca_deveSerRejeitado() {
        TokenService service = servico(CHAVE_FORTE, "", 0);
        String token = tokenAssinadoPor(CHAVE_FORTE, "42", 0L, 0L,
                Instant.now().plusSeconds(600), false);

        assertNull(service.validateAccessToken(token));
    }

    @Test
    void tokenComEpocaDivergente_deveSerRejeitado() {
        TokenService service = servico(CHAVE_FORTE, "", 1);
        String token = tokenAssinadoPor(CHAVE_FORTE, "42", 0L, 0L,
                Instant.now().plusSeconds(600), true);

        assertNull(service.validateAccessToken(token));
    }

    @Test
    void tokenAssinadoPelaChaveAnterior_deveSerAceitoDuranteRotacao() {
        TokenService emRotacao = servico(CHAVE_FORTE, CHAVE_OUTRA, 0);
        String tokenAntigo = tokenAssinadoPor(CHAVE_OUTRA, "42", 0L, 0L,
                Instant.now().plusSeconds(600), true);

        assertNotNull(emRotacao.validateAccessToken(tokenAntigo));

        TokenService semRotacao = servico(CHAVE_FORTE, "", 0);
        assertNull(semRotacao.validateAccessToken(tokenAntigo));
    }

    @Test
    void tokenComSubjectEmail_deveSerRejeitadoQuandoPonteDesligada() {
        TokenService service = servico(CHAVE_FORTE, "", 0);
        String token = tokenAssinadoPor(CHAVE_FORTE, EMAIL_LEGADO, 0L, 0L,
                Instant.now().plusSeconds(600), true);

        assertNull(service.validateAccessToken(token));
    }

    @Test
    void tokenComSubjectEmail_deveSerAceitoSomenteDentroDaPonte() {
        TokenService ativo = servico(CHAVE_FORTE, "", 0, true, PRAZO_FUTURO);
        TokenService expirado = servico(CHAVE_FORTE, "", 0, true, PRAZO_PASSADO);
        String token = tokenAssinadoPor(CHAVE_FORTE, EMAIL_LEGADO, 0L, 0L,
                Instant.now().plusSeconds(600), true);

        TokenClaims claims = ativo.validateAccessToken(token);

        assertNotNull(claims);
        assertNull(claims.usuarioId());
        assertEquals(EMAIL_LEGADO, claims.emailLegado());
        assertNull(expirado.validateAccessToken(token));
    }

    private static TokenService servico(String atual, String anterior, long epoch) {
        return servico(atual, anterior, epoch, false, null);
    }

    private static TokenService servico(String atual, String anterior, long epoch,
                                        boolean legado, String prazo) {
        return new TokenService(
                new JwtKeyProvider(atual, anterior), 2, 30, epoch, legado, prazo);
    }

    private static Usuario usuario() {
        Usuario usuario = new Usuario();
        usuario.setIdUsuario(42L);
        usuario.setEmail(EMAIL_LEGADO);
        return usuario;
    }

    private static String tokenAssinadoPor(String chaveBase64, String subject, Long versao,
                                           Long epoca, Instant expiracao,
                                           boolean comClaimsObrigatorias) {
        byte[] bytes = Base64.getDecoder().decode(chaveBase64.substring("base64:".length()));

        JWTCreator.Builder builder = JWT.create()
                .withIssuer(TokenService.ISSUER)
                .withSubject(subject)
                .withClaim("tipo", "acesso")
                .withIssuedAt(Instant.now().minusSeconds(10))
                .withExpiresAt(expiracao)
                .withKeyId("k1");

        if (comClaimsObrigatorias) {
            builder.withClaim("ver", versao).withClaim("epoch", epoca);
        }

        return builder.sign(Algorithm.HMAC256(bytes));
    }

    private static String base64(String texto) {
        return "base64:" + Base64.getEncoder().encodeToString(texto.getBytes(StandardCharsets.UTF_8));
    }
}
