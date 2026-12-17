package dev.sieve.server.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.address.AddressMatchService;
import dev.sieve.server.config.SieveConfiguration;
import dev.sieve.server.config.SieveProperties;
import dev.sieve.server.dto.ScreeningRequestDto;
import dev.sieve.server.mapper.ScreeningMapper;
import dev.sieve.store.revision.EntityRevisionStore;
import java.nio.file.Path;
import org.springframework.stereotype.Component;

/**
 * Re-runs stored screenings on the Spring server: the shared {@link
 * dev.sieve.store.audit.ScreeningReplayer} with this server's request mapping and settings.
 */
@Component
public class ScreeningReplayer extends dev.sieve.store.audit.ScreeningReplayer {

    /**
     * Creates the replayer.
     *
     * @param revisions where past records are kept
     * @param mapper turns stored requests into screening requests
     * @param properties current screening settings
     * @param recorder knows the algorithm version this server records
     * @param objectMapper reads the stored request and results
     * @param addresses re-runs address screenings
     */
    public ScreeningReplayer(
            EntityRevisionStore revisions,
            ScreeningMapper mapper,
            SieveProperties properties,
            ScreeningAuditRecorder recorder,
            ObjectMapper objectMapper,
            AddressMatchService addresses) {
        super(
                revisions,
                (request, threshold) ->
                        mapper.toDomain(
                                objectMapper.readValue(request, ScreeningRequestDto.class),
                                threshold),
                () -> SieveConfiguration.compositeEngine(properties.screening().evidenceWeights()),
                resolutionDecisions(properties),
                properties.screening().maxResults(),
                properties.onboarding() == null ? 10 : properties.onboarding().maxHits(),
                recorder,
                objectMapper,
                addresses);
    }

    private static Path resolutionDecisions(SieveProperties properties) {
        String file =
                properties.resolution() == null ? null : properties.resolution().decisionsFile();
        return file == null || file.isBlank() ? null : Path.of(file);
    }
}
