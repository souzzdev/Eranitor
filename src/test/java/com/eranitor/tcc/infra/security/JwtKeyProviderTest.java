package com.eranitor.tcc.infra.security;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Usa apenas chaves fictícias geradas em memória. Nenhuma credencial real é lida. */
class JwtKeyProviderTest {

    private static final String CHAVE_FORTE = base64("abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUV");
    private static final String CHAVE_OUTRA = base64("ZYXWVUTSRQPONMLKJIHGFEDCBAzyxwvutsrqponmlkjihgfedcba");

    @Test
    void chaveAusenteOuVazia_deveSerRejeitada() {
        assertThrows(IllegalStateException.class, () -> new JwtKeyProvider(null, ""));
        assertThrows(IllegalStateException.class, () -> new JwtKeyProvider("   ", ""));
    }

    @Test
    void chaveCurta_deveSerRejeitada() {
        assertThrows(IllegalStateException.class, () -> new JwtKeyProvider("abc123", ""));
    }

    @Test
    void chaveFracaPorPadrao_deveSerRejeitada() {
        assertThrows(IllegalStateException.class,
                () -> new JwtKeyProvider("eranitor-senha-com-mais-de-32-caracteres", ""));
        assertThrows(IllegalStateException.class,
                () -> new JwtKeyProvider("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", ""));
    }

    @Test
    void base64Invalido_deveSerRejeitado() {
        assertThrows(IllegalStateException.class, () -> new JwtKeyProvider("base64:@@@", ""));
    }

    @Test
    void base64ComBytesRepetidos_deveSerRejeitado() {
        assertThrows(IllegalStateException.class,
                () -> new JwtKeyProvider(base64(new byte[32]), ""));
    }

    @Test
    void chaveForte_deveSerAceitaSemRotacao() {
        JwtKeyProvider provider = new JwtKeyProvider(CHAVE_FORTE, "");

        assertNotNull(provider.algoritmoAssinatura());
        assertEquals(1, provider.algoritmosVerificacao().size());
        assertFalse(provider.rotacaoAtiva());
    }

    @Test
    void chaveAnteriorValida_deveHabilitarVerificacaoDuranteRotacao() {
        JwtKeyProvider provider = new JwtKeyProvider(CHAVE_FORTE, CHAVE_OUTRA);

        assertTrue(provider.rotacaoAtiva());
        assertEquals(2, provider.algoritmosVerificacao().size());
    }

    @Test
    void chaveAnteriorIgualAtual_naoDeveHabilitarRotacao() {
        JwtKeyProvider provider = new JwtKeyProvider(CHAVE_FORTE, CHAVE_FORTE);

        assertFalse(provider.rotacaoAtiva());
        assertEquals(1, provider.algoritmosVerificacao().size());
    }

    private static String base64(String texto) {
        return "base64:" + Base64.getEncoder().encodeToString(texto.getBytes(StandardCharsets.UTF_8));
    }

    private static String base64(byte[] bytes) {
        return "base64:" + Base64.getEncoder().encodeToString(bytes);
    }
}
