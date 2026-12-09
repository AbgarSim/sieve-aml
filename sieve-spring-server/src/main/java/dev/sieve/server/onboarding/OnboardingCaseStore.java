package dev.sieve.server.onboarding;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.server.config.SieveProperties;
import dev.sieve.server.dto.OnboardingRequestDto;
import dev.sieve.server.dto.OnboardingResponseDto;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Keeps every onboarding scan as a case record: one JSON line holding the request, the result, the
 * threshold and the data it ran against, appended and never rewritten. Holds personal data; keep
 * the file under the retention rules that apply to customer due diligence records.
 */
@Component
public class OnboardingCaseStore {

    private static final Logger log = LoggerFactory.getLogger(OnboardingCaseStore.class);

    private final Optional<Path> file;
    private final ObjectMapper mapper;

    /**
     * Creates the store.
     *
     * @param properties where cases are kept; an empty case file keeps none
     * @param mapper the JSON mapper
     */
    public OnboardingCaseStore(SieveProperties properties, ObjectMapper mapper) {
        String path = properties.onboarding() == null ? "" : properties.onboarding().caseFile();
        this.file = path == null || path.isBlank() ? Optional.empty() : Optional.of(Path.of(path));
        this.mapper = mapper;
    }

    /**
     * Tells whether cases are kept.
     *
     * @return {@code true} when a case file is configured
     */
    public boolean enabled() {
        return file.isPresent();
    }

    /**
     * Appends a case.
     *
     * @param request the scan as asked
     * @param response the result
     */
    public synchronized void save(OnboardingRequestDto request, OnboardingResponseDto response) {
        if (file.isEmpty()) {
            return;
        }
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("caseId", response.caseId());
        record.put("createdAt", response.createdAt().toString());
        record.put("request", request);
        record.put("result", response);
        try {
            Path f = file.get();
            if (f.getParent() != null) {
                Files.createDirectories(f.getParent());
            }
            Files.writeString(
                    f,
                    mapper.writeValueAsString(record) + "\n",
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(
                    "Could not store onboarding case " + response.caseId(), e);
        }
        log.info(
                "Onboarding case stored [caseId={}, verdict={}]",
                response.caseId(),
                response.verdict());
    }

    /**
     * Finds a stored case.
     *
     * @param caseId the case id
     * @return the stored record, empty when there is none
     */
    public synchronized Optional<JsonNode> find(String caseId) {
        if (file.isEmpty() || !Files.exists(file.get())) {
            return Optional.empty();
        }
        String needle = "\"caseId\":\"" + caseId + "\"";
        try (BufferedReader in = Files.newBufferedReader(file.get(), StandardCharsets.UTF_8)) {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.contains(needle)) {
                    JsonNode node = mapper.readTree(line);
                    if (caseId.equals(node.path("caseId").asText())) {
                        return Optional.of(node);
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read onboarding cases", e);
        }
        return Optional.empty();
    }
}
