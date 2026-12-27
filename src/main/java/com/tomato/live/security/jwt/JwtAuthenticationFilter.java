package com.tomato.live.security.jwt;

import com.tomato.live.user.repository.UserRepository;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.dao.DataAccessException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private final JwtService jwt;
    private final UserRepository users;

    public JwtAuthenticationFilter(JwtService jwt, UserRepository users) {
        this.jwt = jwt;
        this.users = users;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            try {
                JwtService.VerifiedToken token = jwt.verify(header.substring(7));
                var user = users.findById(token.userId()).orElseThrow();
                var authentication =
                        new UsernamePasswordAuthenticationToken(
                                user.getId().toString(),
                                null,
                                List.of(
                                        new SimpleGrantedAuthority(
                                                "ROLE_" + user.getRole().name())));
                authentication.setDetails(token.expiresAt());
                SecurityContextHolder.getContext().setAuthentication(authentication);
            } catch (DataAccessException | CannotCreateTransactionException exception) {
                SecurityContextHolder.clearContext();
                response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
                response.setContentType("application/json");
                response.getWriter()
                        .write(
                                "{\"success\":false,\"errorCode\":\"DEPENDENCY_UNAVAILABLE\",\"message\":\"Authentication"
                                    + " service temporarily unavailable\"}");
                return;
            } catch (RuntimeException exception) {
                SecurityContextHolder.clearContext();
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                response.setContentType("application/json");
                response.getWriter()
                        .write(
                                "{\"success\":false,\"errorCode\":\"UNAUTHORIZED\",\"message\":\"Invalid"
                                    + " bearer token\"}");
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
