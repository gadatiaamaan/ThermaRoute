package com.gadatiaamaan.thermaroute.api;

import com.gadatiaamaan.thermaroute.config.ThermaRouteProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** When an API key is set, anything that changes state needs it. Reading never does. */
@Component
public class ApiKeyFilter extends OncePerRequestFilter {

    private final byte[] key;

    public ApiKeyFilter(ThermaRouteProperties props) {
        this.key = props.apiKey() == null || props.apiKey().isBlank() ? null : props.apiKey().getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        boolean changes = !request.getMethod().equals("GET") && !request.getMethod().equals("HEAD")
                && !request.getMethod().equals("OPTIONS");
        if (key != null && changes && request.getRequestURI().startsWith("/api/")) {
            String given = request.getHeader("X-Api-Key");
            if (given == null || !MessageDigest.isEqual(key, given.getBytes(StandardCharsets.UTF_8))) {
                response.setStatus(401);
                response.setContentType("application/json");
                response.getWriter().write("{\"error\":\"This needs the API key, in an X-Api-Key header.\"}");
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
