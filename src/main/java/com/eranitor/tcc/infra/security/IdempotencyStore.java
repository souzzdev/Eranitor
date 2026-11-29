package com.eranitor.tcc.infra.security;

import java.time.Clock;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Coordena operações de escrita repetidas com a mesma chave.
 *
 * <p>Em memória, com o mesmo escopo do rate limiter: adequado ao Web Service
 * único do Render. Em múltiplas instâncias, o store precisa ser compartilhado.</p>
 */
public final class IdempotencyStore {

    public record Resposta(int status, String contentType, byte[] corpo, long expiraEm) {
        public boolean expirada(long agora) {
            return agora >= expiraEm;
        }
    }

    /** `primeiro` distingue quem executa de quem apenas aguarda a resposta. */
    public record Resultado(CompletableFuture<Resposta> futuro, boolean primeiro) {
    }

    private final ConcurrentHashMap<String, CompletableFuture<Resposta>> entradas = new ConcurrentHashMap<>();
    private final long ttlMillis;
    private final Clock relogio;

    public IdempotencyStore(long ttlSeconds) {
        this(ttlSeconds, Clock.systemUTC());
    }

    IdempotencyStore(long ttlSeconds, Clock relogio) {
        this.ttlMillis = Math.max(1, ttlSeconds) * 1000L;
        this.relogio = relogio;
    }

    /** Primeira requisição executa; as demais aguardam o mesmo futuro. */
    public Resultado iniciar(String chave) {
        CompletableFuture<Resposta> novo = new CompletableFuture<>();
        CompletableFuture<Resposta> existente = entradas.putIfAbsent(chave, novo);
        return existente == null ? new Resultado(novo, true) : new Resultado(existente, false);
    }

    public void concluir(String chave, CompletableFuture<Resposta> futuro, int status,
                         String contentType, byte[] corpo) {
        futuro.complete(new Resposta(
                status, contentType, corpo.clone(), relogio.millis() + ttlMillis
        ));

        // Erros transitivos (inclusive 503) não são caches definitivos: uma nova
        // tentativa precisa poder executar depois que o serviço voltar.
        if (status >= 500) {
            entradas.remove(chave, futuro);
        }
        removerExpiradas();
    }

    public void falhar(String chave, CompletableFuture<Resposta> futuro, Throwable erro) {
        futuro.completeExceptionally(erro);
        entradas.remove(chave, futuro);
    }

    public void descartar(String chave, CompletableFuture<Resposta> futuro) {
        entradas.remove(chave, futuro);
    }

    public long agora() {
        return relogio.millis();
    }

    private void removerExpiradas() {
        long agora = relogio.millis();
        entradas.forEach((chave, futuro) -> {
            if (!futuro.isDone()) return;
            Resposta resposta = futuro.join();
            if (resposta.expirada(agora)) entradas.remove(chave, futuro);
        });
    }
}
