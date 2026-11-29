package com.eranitor.tcc.infra.security;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Contadores em memória com janela fixa e expiração automática.
 *
 * <p>Adequado ao Web Service único do Render; em múltiplas instâncias seria
 * necessário um store compartilhado (por exemplo, Redis). Não há bloqueio
 * permanente: ao fim da janela o contador é descartado.</p>
 */
@Component
public class RateLimiter {

    private static final long INTERVALO_LIMPEZA_MS = 60_000;

    private final ConcurrentHashMap<String, Janela> janelas = new ConcurrentHashMap<>();
    private final AtomicLong ultimaLimpeza = new AtomicLong(System.currentTimeMillis());

    private record Janela(int contador, long expiraEm) {
    }

    /** Conta a tentativa e rejeita quando o limite é ultrapassado. */
    public void consumir(String chave, int limite, Duration janela) {
        long agora = System.currentTimeMillis();
        removerExpiradas(agora);

        Janela atual = janelas.compute(chave, (k, v) -> incrementar(v, agora, janela));
        if (atual.contador() > limite) {
            throw new RateLimitExceededException(segundosRestantes(atual.expiraEm(), agora));
        }
    }

    /** Verifica o saldo sem contar a tentativa (usado antes do BCrypt no login). */
    public void verificar(String chave, int limite) {
        long agora = System.currentTimeMillis();
        removerExpiradas(agora);

        Janela atual = janelas.get(chave);
        if (atual != null && atual.expiraEm() > agora && atual.contador() >= limite) {
            throw new RateLimitExceededException(segundosRestantes(atual.expiraEm(), agora));
        }
    }

    /** Registra uma falha de autenticação já ocorrida. */
    public void incrementar(String chave, Duration janela) {
        long agora = System.currentTimeMillis();
        removerExpiradas(agora);
        janelas.compute(chave, (k, v) -> incrementar(v, agora, janela));
    }

    /** Login bem-sucedido zera o contador de falhas da conta. */
    public void resetar(String chave) {
        janelas.remove(chave);
    }

    /** Utilizado pelos testes para isolar cada cenário. */
    public void limpar() {
        janelas.clear();
        ultimaLimpeza.set(System.currentTimeMillis());
    }

    private static Janela incrementar(Janela anterior, long agora, Duration janela) {
        long duracao = janela.toMillis();
        if (duracao <= 0) {
            throw new IllegalArgumentException("A janela do limite deve ser positiva");
        }

        if (anterior == null || anterior.expiraEm() <= agora) {
            return new Janela(1, agora + duracao);
        }

        return new Janela(anterior.contador() + 1, anterior.expiraEm());
    }

    private void removerExpiradas(long agora) {
        long ultima = ultimaLimpeza.get();
        if (agora - ultima < INTERVALO_LIMPEZA_MS
                || !ultimaLimpeza.compareAndSet(ultima, agora)) {
            return;
        }

        janelas.entrySet().removeIf(entrada -> entrada.getValue().expiraEm() <= agora);
    }

    private static long segundosRestantes(long expiraEm, long agora) {
        return Math.max(1, (expiraEm - agora + 999) / 1000);
    }
}
