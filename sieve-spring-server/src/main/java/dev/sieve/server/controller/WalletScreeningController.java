package dev.sieve.server.controller;

import dev.sieve.core.crypto.WalletLookup;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.server.audit.ScreeningAuditRecorder;
import dev.sieve.server.audit.ScreeningAuditRecorder.Caller;
import dev.sieve.server.dto.WalletScreeningRequestDto;
import dev.sieve.server.dto.WalletScreeningResponseDto;
import dev.sieve.server.mapper.ScreeningMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** REST controller for screening a crypto wallet address on its own. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Wallet Screening", description = "Crypto wallet address screening")
public class WalletScreeningController {

    private final EntityIndex entityIndex;
    private final ScreeningMapper mapper;
    private final ScreeningAuditRecorder auditRecorder;

    public WalletScreeningController(
            EntityIndex entityIndex, ScreeningMapper mapper, ScreeningAuditRecorder auditRecorder) {
        this.entityIndex = entityIndex;
        this.mapper = mapper;
        this.auditRecorder = auditRecorder;
    }

    /**
     * Screens a wallet address: an exact match, after per-chain normalisation, against the crypto
     * addresses on the loaded lists, with the records the list links each wallet to.
     *
     * @param requestDto the request
     * @param actor who asks, stored in the audit trail
     * @param reference the caller's customer or case id, stored in the audit trail
     * @return the result
     */
    @PostMapping("/screen/wallet")
    @Operation(
            summary = "Screen a crypto wallet address",
            description =
                    "Exact match of a wallet address against the crypto addresses on the loaded"
                            + " lists. Ethereum-style and bech32 addresses are compared without"
                            + " case; base58 addresses keep their case. Returns the wallet records"
                            + " and the holders each list names.")
    @ApiResponse(responseCode = "200", description = "Wallet screening completed")
    @ApiResponse(responseCode = "400", description = "Invalid request parameters")
    public ResponseEntity<WalletScreeningResponseDto> screenWallet(
            @Valid @RequestBody WalletScreeningRequestDto requestDto,
            @RequestHeader(value = ScreeningController.ACTOR_HEADER, required = false) String actor,
            @RequestHeader(value = ScreeningController.REFERENCE_HEADER, required = false)
                    String reference) {
        long started = System.nanoTime();
        Optional<Set<ListSource>> sources =
                requestDto.sources() == null || requestDto.sources().isEmpty()
                        ? Optional.empty()
                        : Optional.of(
                                requestDto.sources().stream()
                                        .map(ListSource::fromString)
                                        .collect(Collectors.toSet()));
        WalletLookup.Result result =
                WalletLookup.screen(
                        requestDto.address(), entityIndex.all(), sources, entityIndex::findById);
        WalletScreeningResponseDto response =
                new WalletScreeningResponseDto(
                        result.address(),
                        result.normalizedAddress(),
                        result.chain(),
                        result.hit(),
                        result.matches().size(),
                        Instant.now(),
                        result.matches().stream().map(mapper::toEntityDto).toList(),
                        result.holders().stream().map(mapper::toEntityDto).toList(),
                        null);
        Optional<UUID> auditId =
                auditRecorder.recordResult(
                        "WALLET",
                        new Caller(actor, reference),
                        requestDto.address(),
                        requestDto,
                        1.0,
                        result.hit() ? "MATCH" : "NO_MATCH",
                        result.matches().size(),
                        result.hit() ? 1.0 : null,
                        Map.of(
                                "normalizedAddress", String.valueOf(result.normalizedAddress()),
                                "chain", String.valueOf(result.chain()),
                                "matches", ids(result.matches()),
                                "linkedTo", ids(result.holders())),
                        (System.nanoTime() - started) / 1_000_000);
        return ResponseEntity.ok(auditId.map(response::withAuditId).orElse(response));
    }

    private static List<String> ids(List<SanctionedEntity> entities) {
        return entities.stream().map(e -> e.listSource().name() + "/" + e.id()).toList();
    }
}
