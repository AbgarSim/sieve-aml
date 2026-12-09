package dev.sieve.server.controller;

import dev.sieve.core.crypto.WalletLookup;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.model.ListSource;
import dev.sieve.server.dto.WalletScreeningRequestDto;
import dev.sieve.server.dto.WalletScreeningResponseDto;
import dev.sieve.server.mapper.ScreeningMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** REST controller for screening a crypto wallet address on its own. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Wallet Screening", description = "Crypto wallet address screening")
public class WalletScreeningController {

    private final EntityIndex entityIndex;
    private final ScreeningMapper mapper;

    public WalletScreeningController(EntityIndex entityIndex, ScreeningMapper mapper) {
        this.entityIndex = entityIndex;
        this.mapper = mapper;
    }

    /**
     * Screens a wallet address: an exact match, after per-chain normalisation, against the crypto
     * addresses on the loaded lists, with the records the list links each wallet to.
     *
     * @param requestDto the request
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
            @Valid @RequestBody WalletScreeningRequestDto requestDto) {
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
        return ResponseEntity.ok(
                new WalletScreeningResponseDto(
                        result.address(),
                        result.normalizedAddress(),
                        result.chain(),
                        result.hit(),
                        result.matches().size(),
                        Instant.now(),
                        result.matches().stream().map(mapper::toEntityDto).toList(),
                        result.holders().stream().map(mapper::toEntityDto).toList()));
    }
}
