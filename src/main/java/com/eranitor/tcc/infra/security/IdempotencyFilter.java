package com.eranitor.tcc.infra.security;

import com.eranitor.tcc.entity.Usuario;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Executa uma vez cada escrita autenticada com `Idempotency-Key`.
 *
 * <p>Registrado apenas na cadeia do Spring Security, depois do {@link SecurityFilter},
 * para que a chave seja isolada por conta. Requisições repetidas recebem a mesma
 * resposta da primeira, sem gravar outra vez.</p>
 */
public class IdempotencyFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyFilter.class);
    private static final int CHAVE_MAXIMA = 200;
    private static final long ESPERA_DUPLICATA_MS = 5_000L;

    private final IdempotencyStore store;

    public IdempotencyFilter(IdempotencyStore store) {
        this.store = store;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String caminho = request.getRequestURI().substring(request.getContextPath().length());
        String metodo = request.getMethod();
        String chave = request.getHeader("Idempotency-Key");
        return caminho.equals("/ciclos") || caminho.startsWith("/ciclos/")
                || caminho.startsWith("/auth/")
                || !(metodo.equals("POST") || metodo.equals("PUT")
                     || metodo.equals("PATCH") || metodo.equals("DELETE"))
                || chave == null || chave.isBlank();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String chaveBruta = request.getHeader("Idempotency-Key");
        if (chaveBruta.length() > CHAVE_MAXIMA) {
            response.sendError(HttpServletResponse.SC_BAD_REQUEST, "Chave de idempotência muito longa.");
            return;
        }

        String chave = dono() + "|" + hash(chaveBruta);
        IdempotencyStore.Resultado resultado = store.iniciar(chave);

        if (resultado.primeiro()) {
            executarPrimeiraVez(request, response, filterChain, chave, resultado.futuro());
            return;
        }
        repetir(response, filterChain, request, chave, resultado.futuro());
    }

    private void executarPrimeiraVez(HttpServletRequest request, HttpServletResponse response,
                                     FilterChain filterChain, String chave,
                                     CompletableFuture<IdempotencyStore.Resposta> futuro)
            throws ServletException, IOException {
        ContentCachingResponseWrapper wrapper = new ContentCachingResponseWrapper(response);
        try {
            filterChain.doFilter(request, wrapper);
            store.concluir(chave, futuro, wrapper.getStatus(), wrapper.getContentType(),
                    wrapper.getContentAsByteArray());
        } catch (Throwable erro) {
            store.falhar(chave, futuro, erro);
            if (erro instanceof ServletException servlet) throw servlet;
            if (erro instanceof IOException io) throw io;
            if (erro instanceof RuntimeException runtime) throw runtime;
            throw new ServletException(erro);
        } finally {
            wrapper.copyBodyToResponse();
        }
    }

    private void repetir(HttpServletResponse response, FilterChain filterChain, HttpServletRequest request,
                         String chave, CompletableFuture<IdempotencyStore.Resposta> futuro)
            throws ServletException, IOException {
        IdempotencyStore.Resposta resposta;
        try {
            resposta = futuro.get(ESPERA_DUPLICATA_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException erro) {
            Thread.currentThread().interrupt();
            resposta = null;
        } catch (Exception erro) {
            log.warn("Falha ao aguardar operação idempotente: {}", erro.getMessage());
            resposta = null;
        }

        if (resposta != null && !resposta.expirada(store.agora())) {
            response.setStatus(resposta.status());
            if (resposta.contentType() != null) response.setContentType(resposta.contentType());
            response.setContentLength(resposta.corpo().length);
            response.getOutputStream().write(resposta.corpo());
            return;
        }

        store.descartar(chave, futuro);
        if (resposta != null) {
            // Cache expirado: a operação pode executar novamente como uma nova chave.
            filterChain.doFilter(request, response);
        } else {
            response.sendError(HttpServletResponse.SC_CONFLICT,
                    "Operação duplicada ainda em andamento. Tente novamente.");
        }
    }

    private String dono() {
        Authentication autenticacao = SecurityContextHolder.getContext().getAuthentication();
        if (autenticacao != null && autenticacao.getPrincipal() instanceof Usuario usuario
                && usuario.getIdUsuario() != null) {
            return "usuario:" + usuario.getIdUsuario();
        }
        return "anon";
    }

    private static String hash(String valor) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(valor.getBytes(StandardCharsets.UTF_8));
            StringBuilder texto = new StringBuilder(digest.length * 2);
            for (byte b : digest) texto.append(String.format("%02x", b));
            return texto.toString();
        } catch (NoSuchAlgorithmException erro) {
            throw new IllegalStateException("SHA-256 indisponível", erro);
        }
    }
}
