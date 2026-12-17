package dev.sieve.server.handler;

import io.vertx.core.http.HttpServerResponse;
import io.vertx.ext.web.RoutingContext;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The gate in front of the stored compliance records (audit trail, decisions): the Spring server's
 * rule that they need a database and a bearer token ({@code SIEVE_AUDIT_TOKEN}; while it is empty
 * every request is refused with 403). Each allowed request is logged on {@code
 * dev.sieve.audit.access}.
 */
final class StoreAccess {

    private static final Logger access = LoggerFactory.getLogger("dev.sieve.audit.access");
    private static final String BEARER = "Bearer ";

    private final boolean stored;
    private final String token;
    private final String withoutDatabase;

    /**
     * Creates the gate.
     *
     * @param stored whether a database is configured
     * @param token the bearer token callers must send; blank keeps the endpoints closed
     * @param withoutDatabase the 404 message when there is no database
     */
    StoreAccess(boolean stored, String token, String withoutDatabase) {
        this.stored = stored;
        this.token = token == null ? "" : token.strip();
        this.withoutDatabase = withoutDatabase;
    }

    /**
     * Checks a request, answering it with 404, 403 or 401 when it may not go on.
     *
     * @param ctx the request
     * @return {@code true} when the request may go on
     */
    boolean allowed(RoutingContext ctx) {
        if (!stored) {
            error(ctx.response(), 404, withoutDatabase);
            return false;
        }
        if (token.isEmpty()) {
            error(
                    ctx.response(),
                    403,
                    "These endpoints stay closed until SIEVE_AUDIT_TOKEN is set");
            return false;
        }
        String header = ctx.request().getHeader("Authorization");
        String given =
                header != null && header.regionMatches(true, 0, BEARER, 0, BEARER.length())
                        ? header.substring(BEARER.length()).strip()
                        : "";
        String remote =
                ctx.request().remoteAddress() == null ? null : ctx.request().remoteAddress().host();
        if (!MessageDigest.isEqual(
                given.getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8))) {
            access.warn(
                    "Audit read refused [method={}, path={}, remote={}]",
                    ctx.request().method(),
                    ctx.request().path(),
                    remote);
            ctx.response().putHeader("WWW-Authenticate", "Bearer");
            error(ctx.response(), 401, "A valid bearer token is required");
            return false;
        }
        access.info(
                "Audit read [method={}, path={}, query={}, actor={}, remote={}]",
                ctx.request().method(),
                ctx.request().path(),
                ctx.request().query(),
                ctx.request().getHeader(ScreeningHandler.ACTOR_HEADER),
                remote);
        return true;
    }

    /**
     * Answers with a JSON error body {@code {"error": message}}.
     *
     * @param response the response
     * @param status the HTTP status
     * @param message the message
     */
    static void error(HttpServerResponse response, int status, String message) {
        response.setStatusCode(status)
                .putHeader("content-type", "application/json")
                .end("{\"error\":\"" + message.replace("\\", "/").replace("\"", "'") + "\"}");
    }
}
