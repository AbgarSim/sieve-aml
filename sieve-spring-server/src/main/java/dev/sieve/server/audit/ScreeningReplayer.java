package dev.sieve.server.audit;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.address.AddressMatchService;
import dev.sieve.match.onboarding.OnboardingHit;
import dev.sieve.match.onboarding.OnboardingResult;
import dev.sieve.match.onboarding.OnboardingScreener;
import dev.sieve.match.onboarding.PartyResult;
import dev.sieve.server.config.SieveConfiguration;
import dev.sieve.server.config.SieveProperties;
import dev.sieve.server.controller.OnboardingController;
import dev.sieve.server.dto.OnboardingRequestDto;
import dev.sieve.server.dto.ScreeningRequestDto;
import dev.sieve.server.mapper.ScreeningMapper;
import dev.sieve.store.audit.AuditEntry;
import dev.sieve.store.revision.EntityRevisionStore;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Re-runs stored screenings on the Spring server: the shared {@link
 * dev.sieve.store.audit.ScreeningReplayer} with this server's request mapping and settings, plus
 * onboarding screenings.
 */
@Component
public class ScreeningReplayer extends dev.sieve.store.audit.ScreeningReplayer {

    private final SieveProperties properties;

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
                recorder,
                objectMapper,
                addresses);
        this.properties = properties;
    }

    private static Path resolutionDecisions(SieveProperties properties) {
        String file =
                properties.resolution() == null ? null : properties.resolution().decisionsFile();
        return file == null || file.isBlank() ? null : Path.of(file);
    }

    @Override
    protected boolean supports(String kind) {
        return "ONBOARDING".equals(kind) || super.supports(kind);
    }

    @Override
    protected Compared compareOther(AuditEntry e, Snapshot snapshot) throws IOException {
        if (!"ONBOARDING".equals(e.kind())) {
            return super.compareOther(e, snapshot);
        }
        OnboardingRequestDto dto = objectMapper.readValue(e.request(), OnboardingRequestDto.class);
        int maxHits = properties.onboarding() == null ? 10 : properties.onboarding().maxHits();
        OnboardingResult r =
                new OnboardingScreener(snapshot.engine(e))
                        .screen(
                                OnboardingController.profile(dto),
                                snapshot.index(),
                                e.threshold(),
                                maxHits);
        Map<String, Object> stored = objectMapper.readValue(e.result(), new TypeReference<>() {});
        List<Map<String, Object>> then = new ArrayList<>();
        for (Object party : (List<?>) stored.getOrDefault("parties", List.of())) {
            for (Object h : ((Map<?, ?>) party).get("hits") instanceof List<?> l ? l : List.of()) {
                Map<?, ?> hit = (Map<?, ?>) h;
                Object score = hit.get("score");
                then.add(
                        hit(
                                String.valueOf(hit.get("key")),
                                score instanceof Number n ? n.doubleValue() : null));
            }
        }
        List<Map<String, Object>> now = new ArrayList<>();
        for (PartyResult p : r.parties()) {
            for (OnboardingHit h : p.hits()) {
                now.add(hit(h.entity(), Math.round(h.score() * 100) / 100.0));
            }
        }
        String verdictThen = String.valueOf(stored.get("verdict"));
        String verdictNow = r.verdict().name().toLowerCase(Locale.ROOT);
        return new Compared(
                then,
                now,
                verdictThen.equals(verdictNow)
                        ? List.of()
                        : List.of(field("verdict", verdictThen, verdictNow)));
    }
}
