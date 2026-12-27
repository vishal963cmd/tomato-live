package com.tomato.live.security.ratelimit;

import jakarta.servlet.*;
import jakarta.servlet.http.*;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 5)
public class RateLimitFilter extends OncePerRequestFilter {
    private final RedisRateLimiter limiter;

    public RateLimitFilter(RedisRateLimiter l) {
        limiter = l;
    }

    protected void doFilterInternal(
            HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        var p = RedisRateLimiter.policy(req.getRequestURI());
        if (p == null) {
            chain.doFilter(req, res);
            return;
        }
        String client = req.getRemoteAddr() == null ? "unknown" : req.getRemoteAddr();
        try {
            if (!limiter.allow(
                    "rate:" + req.getRequestURI() + ":" + client, p.limit(), p.window())) {
                res.setStatus(429);
                res.setHeader("Retry-After", "60");
                res.setContentType("application/json");
                res.getWriter()
                        .write(
                                "{\"success\":false,\"errorCode\":\"RATE_LIMITED\",\"message\":\"Too"
                                    + " many requests\"}");
                return;
            }
        } catch (RuntimeException ex) {
            res.setStatus(503);
            res.setContentType("application/json");
            res.getWriter()
                    .write(
                            "{\"success\":false,\"errorCode\":\"RATE_LIMIT_UNAVAILABLE\",\"message\":\"Request"
                                + " temporarily unavailable\"}");
            return;
        }
        chain.doFilter(req, res);
    }
}
