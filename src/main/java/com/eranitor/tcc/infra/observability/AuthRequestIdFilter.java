package com.eranitor.tcc.infra.observability;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/** Correlaciona logs de /auth/** com o identificador devolvido ao cliente. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class AuthRequestIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Request-ID";

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/auth/");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        String id = requestIdCliente(request.getHeader(HEADER));
        MDC.put(AuthMetrics.REQUEST_ID_MDC, id);
        response.setHeader(HEADER, id);

        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(AuthMetrics.REQUEST_ID_MDC);
        }
    }

    private String requestIdCliente(String cabecalho) {
        if (cabecalho != null && cabecalho.matches("[A-Za-z0-9._-]{1,64}")) {
            return cabecalho;
        }
        return UUID.randomUUID().toString();
    }
}
