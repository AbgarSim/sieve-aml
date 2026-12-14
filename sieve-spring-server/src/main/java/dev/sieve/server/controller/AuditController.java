package dev.sieve.server.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.server.audit.AuditRecord;
import dev.sieve.server.audit.AuditTrail;
import dev.sieve.server.audit.AuditTrail.AuditFilter;
import dev.sieve.server.audit.ChainVerification;
import dev.sieve.server.audit.ScreeningReplayer;
import dev.sieve.server.dto.AuditPageDto;
import dev.sieve.server.dto.AuditRecordDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

/** Reads, exports and verifies the screening audit trail. */
@RestController
@RequestMapping("/api/v1/audit")
@Tag(
        name = "Audit",
        description = "Append-only record of every screening: request, results, versions")
public class AuditController {

    private static final int MAX_PAGE = 500;

    private final AuditTrail trail;
    private final ObjectMapper objectMapper;
    private final ScreeningReplayer replayer;

    /**
     * Creates the controller.
     *
     * @param trail the audit trail
     * @param objectMapper writes the export lines
     * @param replayer re-runs a stored screening against the data it used
     */
    public AuditController(
            AuditTrail trail, ObjectMapper objectMapper, ScreeningReplayer replayer) {
        this.trail = trail;
        this.objectMapper = objectMapper;
        this.replayer = replayer;
    }

    /**
     * Re-runs a stored screening against the dataset version it used.
     *
     * @param id the auditId
     * @return the re-run's results and how they compare, or 404
     */
    @PostMapping("/{id}/replay")
    @Operation(
            summary = "Re-run a stored screening against the data it used",
            description =
                    "Rebuilds the records of the dataset version the screening ran against, checks"
                            + " them against that version's content digest, runs the stored request"
                            + " again and compares the results with the stored ones. Name, batch"
                            + " and identifier screenings can be re-run; the first call for a"
                            + " version takes a few seconds while its records are loaded.")
    public ResponseEntity<ScreeningReplayer.Replay> replay(@PathVariable UUID id) {
        return trail.find(id)
                .map(replayer::replay)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * Lists stored screenings, newest first.
     *
     * @return a page of records
     */
    @GetMapping
    @Operation(summary = "List stored screenings, newest first")
    public AuditPageDto list(
            @Parameter(description = "Recorded at or after (ISO-8601)")
                    @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
                    Instant from,
            @Parameter(description = "Recorded before (ISO-8601)")
                    @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
                    Instant to,
            @Parameter(description = "Screened value contains this text")
                    @RequestParam(required = false)
                    String q,
            @Parameter(description = "MATCH or NO_MATCH") @RequestParam(required = false)
                    String outcome,
            @Parameter(description = "Exact actor") @RequestParam(required = false) String actor,
            @Parameter(description = "Exact reference") @RequestParam(required = false)
                    String reference,
            @Parameter(description = "Only records before this position (paging)")
                    @RequestParam(required = false)
                    Long before,
            @Parameter(description = "Page size, at most 500") @RequestParam(defaultValue = "50")
                    int limit) {
        int size = Math.max(1, Math.min(limit, MAX_PAGE));
        List<AuditRecord> records =
                trail.list(filter(from, to, q, outcome, actor, reference), before, size);
        Long next = records.size() == size ? records.get(records.size() - 1).seq() : null;
        return new AuditPageDto(records.stream().map(AuditRecordDto::from).toList(), next);
    }

    /**
     * Returns one stored screening.
     *
     * @param id the auditId from the screening response
     * @return the record, or 404
     */
    @GetMapping("/{id}")
    @Operation(summary = "One stored screening by its auditId")
    public ResponseEntity<AuditRecordDto> get(@PathVariable UUID id) {
        return trail.find(id)
                .map(AuditRecordDto::from)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * Streams stored screenings as JSON lines, oldest first.
     *
     * @return one JSON record per line
     */
    @GetMapping("/export")
    @Operation(
            summary = "Export stored screenings as JSON lines, oldest first",
            description =
                    "Each line is one record with its hash, so the chain can be checked outside"
                            + " Sieve. Same filters as the list.")
    public ResponseEntity<StreamingResponseBody> export(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
                    Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
                    Instant to,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String outcome,
            @RequestParam(required = false) String actor,
            @RequestParam(required = false) String reference) {
        AuditFilter filter = filter(from, to, q, outcome, actor, reference);
        StreamingResponseBody body =
                out -> {
                    Writer writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
                    try {
                        trail.export(
                                filter,
                                rec -> {
                                    try {
                                        writer.write(
                                                objectMapper.writeValueAsString(
                                                        AuditRecordDto.from(rec)));
                                        writer.write('\n');
                                    } catch (IOException e) {
                                        throw new UncheckedIOException(e);
                                    }
                                });
                    } catch (UncheckedIOException e) {
                        throw e.getCause();
                    }
                    writer.flush();
                };
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/x-ndjson"))
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"sieve-audit.jsonl\"")
                .body(body);
    }

    /**
     * Checks the hash chain of the whole trail.
     *
     * @return whether the trail is intact, and the hash of its last record
     */
    @GetMapping("/verify")
    @Operation(
            summary = "Check that no stored screening was changed or removed",
            description =
                    "Recomputes every record's hash and its link to the record before. Note the"
                            + " returned headHash: a later check that still reaches it proves"
                            + " nothing up to that point changed.")
    public ChainVerification verify() {
        return trail.verify();
    }

    private static AuditFilter filter(
            Instant from, Instant to, String q, String outcome, String actor, String reference) {
        return new AuditFilter(
                from,
                to,
                blankToNull(q),
                outcome == null || outcome.isBlank()
                        ? null
                        : outcome.strip().toUpperCase(Locale.ROOT),
                blankToNull(actor),
                blankToNull(reference));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
