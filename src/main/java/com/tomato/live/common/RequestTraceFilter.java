package com.tomato.live.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

@Component
public class RequestTraceFilter extends OncePerRequestFilter {
    private static final Logger LOG = LoggerFactory.getLogger(RequestTraceFilter.class);

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String traceId = suppliedOrGenerated(request.getHeader("X-Trace-Id"));
        String correlationId = suppliedOrGenerated(request.getHeader("X-Correlation-Id"));
        String requestId = suppliedOrGenerated(request.getHeader("X-Request-Id"));
        Map<String, String> previousMdc = MDC.getCopyOfContextMap();
        long started = System.nanoTime();

        MDC.put("traceId", traceId);
        MDC.put("correlationId", correlationId);
        MDC.put("requestId", requestId);
        response.setHeader("X-Trace-Id", traceId);
        response.setHeader("X-Correlation-Id", correlationId);
        response.setHeader("X-Request-Id", requestId);
        try {
            chain.doFilter(request, response);
        } finally {
            LOG.info(
                    "api_request method={} endpoint={} statusCode={} durationMs={} outcome={}",
                    request.getMethod(),
                    request.getRequestURI(),
                    response.getStatus(),
                    (System.nanoTime() - started) / 1_000_000,
                    response.getStatus() < 400 ? "SUCCESS" : "FAILED");
            if (previousMdc == null) {
                MDC.clear();
            } else {
                MDC.setContextMap(previousMdc);
            }
        }
    }

    private String suppliedOrGenerated(String candidate) {
        return isValid(candidate) ? candidate : UUID.randomUUID().toString();
    }

    private boolean isValid(String candidate) {
        return candidate != null && candidate.matches("[A-Za-z0-9._-]{1,100}");
    }
}
