package com.eranitor.tcc.infra.observability;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.util.function.Supplier;

/**
 * Medições de autenticação em logs estruturados (key=value).
 * Nunca registra email, senha, hash, token ou dados pessoais.
 */
public final class AuthMetrics {

    public static final String REQUEST_ID_MDC = "requestId";

    private static final Logger log = LoggerFactory.getLogger(AuthMetrics.class);

    private AuthMetrics() {
    }

    public static <T> T timed(String operacao, Supplier<T> acao) {
        long inicio = System.nanoTime();
        try {
            return acao.get();
        } finally {
            registrar(operacao, inicio);
        }
    }

    public static void run(String operacao, Runnable acao) {
        long inicio = System.nanoTime();
        try {
            acao.run();
        } finally {
            registrar(operacao, inicio);
        }
    }

    public static String requestId() {
        String id = MDC.get(REQUEST_ID_MDC);
        return id == null ? "sem-request" : id;
    }

    private static void registrar(String operacao, long inicioNanos) {
        long duracaoMs = (System.nanoTime() - inicioNanos) / 1_000_000;
        log.info("auth_perf operation={} request_id={} duration_ms={}", operacao, requestId(), duracaoMs);
    }
}
