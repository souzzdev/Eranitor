package com.eranitor.tcc.infra.security;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Regras puras da coordenação de escritas repetidas. */
class IdempotencyStoreTest {

    private static final byte[] CORPO = "ok".getBytes(StandardCharsets.UTF_8);

    @Test
    void requisicoesConcorrentesComMesmaChaveTemApenasUmDono() {
        IdempotencyStore store = new IdempotencyStore(60, new RelogioTeste(0));

        List<IdempotencyStore.Resultado> resultados = IntStream.range(0, 20)
                .mapToObj(i -> store.iniciar("chave"))
                .toList();

        assertEquals(1, resultados.stream().filter(IdempotencyStore.Resultado::primeiro).count());
        assertTrue(resultados.stream().allMatch(r -> r.futuro() == resultados.getFirst().futuro()));

        IdempotencyStore.Resultado dono = resultados.stream()
                .filter(IdempotencyStore.Resultado::primeiro)
                .findFirst()
                .orElseThrow();
        store.concluir("chave", dono.futuro(), 201, "application/json", CORPO);

        assertTrue(resultados.stream().allMatch(r -> r.futuro().isDone()));
    }

    @Test
    void respostaBemSucedidaEhReutilizadaPelaDuplicata() {
        IdempotencyStore store = new IdempotencyStore(60, new RelogioTeste(0));
        IdempotencyStore.Resultado dono = store.iniciar("chave");
        store.concluir("chave", dono.futuro(), 201, "application/json", CORPO);

        IdempotencyStore.Resultado duplicata = store.iniciar("chave");

        assertFalse(duplicata.primeiro());
        IdempotencyStore.Resposta resposta = duplicata.futuro().join();
        assertEquals(201, resposta.status());
        assertEquals("ok", new String(resposta.corpo(), StandardCharsets.UTF_8));
    }

    @Test
    void erro503NaoEhCacheado() {
        IdempotencyStore store = new IdempotencyStore(60, new RelogioTeste(0));
        IdempotencyStore.Resultado dono = store.iniciar("chave");
        store.concluir("chave", dono.futuro(), 503, "application/json", CORPO);

        IdempotencyStore.Resultado novaTentativa = store.iniciar("chave");

        assertTrue(novaTentativa.primeiro());
    }

    @Test
    void respostaExpiradaPodeSerDescartadaParaNovaExecucao() {
        RelogioTeste relogio = new RelogioTeste(0);
        IdempotencyStore store = new IdempotencyStore(1, relogio);
        IdempotencyStore.Resultado dono = store.iniciar("chave");
        store.concluir("chave", dono.futuro(), 201, "application/json", CORPO);

        relogio.avancar(1_001);
        assertTrue(dono.futuro().join().expirada(store.agora()));

        store.descartar("chave", dono.futuro());
        IdempotencyStore.Resultado novaTentativa = store.iniciar("chave");
        assertTrue(novaTentativa.primeiro());
    }

    @Test
    void falhaNaExecucaoLiberaAChave() {
        IdempotencyStore store = new IdempotencyStore(60, new RelogioTeste(0));
        IdempotencyStore.Resultado dono = store.iniciar("chave");

        store.falhar("chave", dono.futuro(), new IllegalStateException("falha"));

        assertTrue(dono.futuro().isCompletedExceptionally());
        IdempotencyStore.Resultado novaTentativa = store.iniciar("chave");
        assertTrue(novaTentativa.primeiro());
    }

    private static final class RelogioTeste extends Clock {
        private long millis;

        private RelogioTeste(long millis) {
            this.millis = millis;
        }

        private void avancar(long delta) {
            millis += delta;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis);
        }
    }
}
