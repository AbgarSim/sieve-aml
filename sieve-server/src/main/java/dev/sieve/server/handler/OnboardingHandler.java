package dev.sieve.server.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.store.onboarding.OnboardingApi;
import dev.sieve.store.onboarding.OnboardingRequestDto;
import io.vertx.core.buffer.Buffer;
import io.vertx.ext.web.RoutingContext;
import java.io.IOException;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Handles /api/v1/onboarding on the Vert.x server: the one-call customer scan and its stored cases,
 * with the Spring server's request, response and case file. Needs no database; the scan is stored
 * in the audit trail when there is one.
 */
public final class OnboardingHandler {

    private static final Logger log = LoggerFactory.getLogger(OnboardingHandler.class);

    private final OnboardingApi onboarding;
    private final ObjectMapper objectMapper;

    /**
     * Creates the handler.
     *
     * @param onboarding the shared scan
     * @param objectMapper reads requests and writes responses
     */
    public OnboardingHandler(OnboardingApi onboarding, ObjectMapper objectMapper) {
        this.onboarding = onboarding;
        this.objectMapper = objectMapper;
    }

    /** POST /api/v1/onboarding/screen: screens a customer, its related parties and wallets. */
    public void handleScreen(RoutingContext ctx) {
        Buffer buffer = ctx.body() == null ? null : ctx.body().buffer();
        OnboardingRequestDto request;
        try {
            if (buffer == null || buffer.length() == 0) {
                throw new IllegalArgumentException("A JSON body is required");
            }
            request = objectMapper.readValue(buffer.getBytes(), OnboardingRequestDto.class);
        } catch (IOException | IllegalArgumentException e) {
            StoreAccess.error(ctx.response(), 400, "The body is not a valid onboarding request");
            return;
        }
        Optional<String> problem = OnboardingApi.problem(request);
        if (problem.isPresent()) {
            StoreAccess.error(ctx.response(), 400, problem.get());
            return;
        }
        String actor = ctx.request().getHeader(ScreeningHandler.ACTOR_HEADER);
        String reference = ctx.request().getHeader(ScreeningHandler.REFERENCE_HEADER);
        ctx.vertx()
                .executeBlocking(
                        () ->
                                objectMapper.writeValueAsBytes(
                                        onboarding.screen(request, actor, reference)),
                        false)
                .onSuccess(bytes -> json(ctx, bytes))
                .onFailure(
                        e -> {
                            log.error("Onboarding scan failed", e);
                            StoreAccess.error(ctx.response(), 500, String.valueOf(e.getMessage()));
                        });
    }

    /** GET /api/v1/onboarding/cases/:caseId: a stored case as it was written, or 404. */
    public void handleCase(RoutingContext ctx) {
        String caseId = ctx.pathParam("caseId");
        ctx.vertx()
                .executeBlocking(() -> onboarding.findCase(caseId), false)
                .onSuccess(
                        found ->
                                found.ifPresentOrElse(
                                        node ->
                                                json(
                                                        ctx,
                                                        node.toString()
                                                                .getBytes(
                                                                        java.nio.charset
                                                                                .StandardCharsets
                                                                                .UTF_8)),
                                        () ->
                                                StoreAccess.error(
                                                        ctx.response(),
                                                        404,
                                                        "No onboarding case " + caseId)))
                .onFailure(
                        e -> {
                            log.error("Onboarding case read failed", e);
                            StoreAccess.error(ctx.response(), 500, String.valueOf(e.getMessage()));
                        });
    }

    private static void json(RoutingContext ctx, byte[] bytes) {
        ctx.response()
                .setStatusCode(200)
                .putHeader("content-type", "application/json")
                .putHeader("content-length", String.valueOf(bytes.length))
                .end(Buffer.buffer(bytes));
    }
}
