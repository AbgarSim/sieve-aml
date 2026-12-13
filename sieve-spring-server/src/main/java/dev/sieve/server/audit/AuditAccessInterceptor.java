package dev.sieve.server.audit;

import dev.sieve.server.config.SieveProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Guards {@code /api/v1/audit}: the trail holds every name and detail ever screened, so it is read
 * only with the bearer token set in {@code sieve.audit.read-token}. Without a token configured the
 * endpoints refuse every request. Every read that passes is logged, so access to the trail is on
 * record too.
 */
public class AuditAccessInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger("dev.sieve.audit.access");
    private static final String BEARER = "Bearer ";

    private final ObjectProvider<SieveProperties> properties;

    /**
     * Creates the guard.
     *
     * @param properties holds the read token; read on each request
     */
    public AuditAccessInterceptor(ObjectProvider<SieveProperties> properties) {
        this.properties = properties;
    }

    @Override
    public boolean preHandle(
            HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        String token = configuredToken();
        if (token.isEmpty()) {
            refuse(
                    response,
                    HttpServletResponse.SC_FORBIDDEN,
                    "The audit trail cannot be read until sieve.audit.read-token is set");
            return false;
        }
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        String given =
                header != null && header.regionMatches(true, 0, BEARER, 0, BEARER.length())
                        ? header.substring(BEARER.length()).strip()
                        : "";
        if (!MessageDigest.isEqual(
                given.getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8))) {
            log.warn(
                    "Audit read refused [path={}, remote={}]",
                    request.getRequestURI(),
                    request.getRemoteAddr());
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            refuse(
                    response,
                    HttpServletResponse.SC_UNAUTHORIZED,
                    "A valid bearer token is required");
            return false;
        }
        log.info(
                "Audit read [path={}, query={}, actor={}, remote={}]",
                request.getRequestURI(),
                request.getQueryString(),
                request.getHeader("X-Sieve-Actor"),
                request.getRemoteAddr());
        return true;
    }

    private String configuredToken() {
        SieveProperties p = properties.getIfAvailable();
        if (p == null || p.audit() == null || p.audit().readToken() == null) {
            return "";
        }
        return p.audit().readToken().strip();
    }

    private static void refuse(HttpServletResponse response, int status, String message)
            throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"error\":\"" + message + "\"}");
    }
}
