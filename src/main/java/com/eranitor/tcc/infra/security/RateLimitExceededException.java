package com.eranitor.tcc.infra.security;

/** Limite de requisições excedido. A resposta é sempre temporária (429). */
public class RateLimitExceededException extends RuntimeException {

    public static final String MENSAGEM = "Muitas tentativas. Tente novamente em instantes.";

    private final long retryAfterSeconds;

    public RateLimitExceededException(long retryAfterSeconds) {
        super(MENSAGEM);
        this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
