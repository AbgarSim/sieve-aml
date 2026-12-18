package dev.sieve.server.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.store.StoreRequestException;
import dev.sieve.store.subjectaccess.SubjectAccess;
import dev.sieve.store.subjectaccess.SubjectAccessLetter;
import dev.sieve.store.subjectaccess.SubjectAccessRequest;
import dev.sieve.store.subjectaccess.SubjectAccessResult;
import io.vertx.core.buffer.Buffer;
import io.vertx.ext.web.RoutingContext;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Handles /api/v1/subject-access on the Vert.x server: drafts the answer to a data subject access
 * request (Article 15 GDPR) from the stored screenings, decisions and monitoring. Same paths,
 * fields and bearer token as the Spring server; needs a database.
 */
public final class SubjectAccessHandler {

    private static final Logger log = LoggerFactory.getLogger(SubjectAccessHandler.class);

    private final Optional<SubjectAccess> subjectAccess;
    private final StoreAccess access;
    private final ObjectMapper objectMapper;

    /**
     * Creates the handler.
     *
     * @param subjectAccess drafts the reports, empty when no database is configured
     * @param token the bearer token callers must send; blank keeps the endpoints closed
     * @param objectMapper reads requests and writes responses
     */
    public SubjectAccessHandler(
            Optional<SubjectAccess> subjectAccess, String token, ObjectMapper objectMapper) {
        this.subjectAccess = subjectAccess;
        this.access =
                new StoreAccess(
                        subjectAccess.isPresent(),
                        token,
                        "Subject access reports need a database: set SIEVE_DATABASE_URL");
        this.objectMapper = objectMapper;
    }

    /** POST /api/v1/subject-access/items: lists what is stored about the requester. */
    public void handleItems(RoutingContext ctx) {
        if (!access.allowed(ctx)) {
            return;
        }
        Optional<SubjectAccessRequest> request = request(ctx);
        if (request.isEmpty()) {
            return;
        }
        run(
                ctx,
                () -> json(subjectAccess.orElseThrow().find(request.get())),
                "application/json",
                null);
    }

    /**
     * POST /api/v1/subject-access/report: makes the report and records the answer; {@code
     * format=markdown} returns the letter alone.
     */
    public void handleReport(RoutingContext ctx) {
        if (!access.allowed(ctx)) {
            return;
        }
        Optional<SubjectAccessRequest> request = request(ctx);
        if (request.isEmpty()) {
            return;
        }
        boolean markdown = "markdown".equalsIgnoreCase(ctx.request().getParam("format"));
        String actor = ctx.request().getHeader(ScreeningHandler.ACTOR_HEADER);
        String[] reportId = new String[1];
        run(
                ctx,
                () -> {
                    SubjectAccessResult result =
                            subjectAccess.orElseThrow().report(request.get(), actor);
                    reportId[0] = result.report().reportId();
                    return markdown
                            ? SubjectAccessLetter.markdown(result.report(), objectMapper)
                                    .getBytes(StandardCharsets.UTF_8)
                            : json(result);
                },
                markdown ? "text/markdown;charset=UTF-8" : "application/json",
                reportId);
    }

    private Optional<SubjectAccessRequest> request(RoutingContext ctx) {
        Buffer buffer = ctx.body() == null ? null : ctx.body().buffer();
        if (buffer == null || buffer.length() == 0) {
            StoreAccess.error(ctx.response(), 400, "A JSON body is required");
            return Optional.empty();
        }
        try {
            return Optional.of(
                    objectMapper.readValue(buffer.getBytes(), SubjectAccessRequest.class));
        } catch (IOException e) {
            StoreAccess.error(ctx.response(), 400, "The body is not a valid request");
            return Optional.empty();
        }
    }

    private byte[] json(Object value) throws IOException {
        return objectMapper.writeValueAsBytes(value);
    }

    private interface Work {
        byte[] run() throws Exception;
    }

    private void run(RoutingContext ctx, Work work, String contentType, String[] reportId) {
        ctx.vertx()
                .executeBlocking(work::run, false)
                .onSuccess(
                        bytes -> {
                            if (reportId != null && reportId[0] != null) {
                                ctx.response().putHeader("X-Sieve-Report-Id", reportId[0]);
                            }
                            ctx.response()
                                    .setStatusCode(200)
                                    .putHeader("content-type", contentType)
                                    .putHeader("content-length", String.valueOf(bytes.length))
                                    .end(Buffer.buffer(bytes));
                        })
                .onFailure(
                        e -> {
                            if (e instanceof StoreRequestException refused) {
                                StoreAccess.error(
                                        ctx.response(), refused.status(), refused.getMessage());
                            } else {
                                log.error("Subject access request failed", e);
                                StoreAccess.error(
                                        ctx.response(), 500, String.valueOf(e.getMessage()));
                            }
                        });
    }
}
