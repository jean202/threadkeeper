package com.jean325.threadkeeper.global.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jean325.threadkeeper.global.error.ApiErrorResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Refuses requests whose Host header is not a loopback name. Binding to
 * 127.0.0.1 keeps the network out, but not a page in the user's own browser:
 * with DNS rebinding, attacker.example resolves to 127.0.0.1, the browser
 * treats the API as same-origin and CORS never runs. The Host header still
 * says attacker.example, so this is where such a request is turned away.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class LoopbackHostFilter extends OncePerRequestFilter {

    private final Set<String> allowedHosts;
    private final ObjectMapper objectMapper;

    public LoopbackHostFilter(
            @Value("${threadkeeper.web.allowed-hosts:localhost,127.0.0.1,[::1]}") String allowedHosts,
            ObjectMapper objectMapper
    ) {
        this.allowedHosts = Arrays.stream(allowedHosts.split(","))
                .map(String::trim)
                .filter(host -> !host.isEmpty())
                .map(host -> host.toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // Browsers always send Host; only a bare HTTP/1.0 client leaves it out,
        // and then the name is the address the connection actually reached.
        String header = request.getHeader("Host");
        String host = header == null ? hostName(request.getServerName()) : hostName(header);
        if (allowedHosts.contains(host)) {
            chain.doFilter(request, response);
            return;
        }
        response.setStatus(HttpStatus.FORBIDDEN.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(response.getWriter(), new ApiErrorResponse(
                "HOST_NOT_ALLOWED",
                "Requests must address the API as localhost or 127.0.0.1.",
                List.of()));
    }

    /** The host part of a Host header, without its port; "" when absent. */
    static String hostName(String header) {
        if (header == null) return "";
        String host = header.trim().toLowerCase(Locale.ROOT);
        if (host.startsWith("[")) {
            int end = host.indexOf(']');
            return end < 0 ? host : host.substring(0, end + 1);
        }
        int colon = host.lastIndexOf(':');
        return colon < 0 ? host : host.substring(0, colon);
    }
}
