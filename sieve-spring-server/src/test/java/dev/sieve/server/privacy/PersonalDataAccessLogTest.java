package dev.sieve.server.privacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import dev.sieve.server.config.SieveProperties;
import dev.sieve.server.dto.EntityPageDto;
import dev.sieve.server.mapper.ScreeningMapper;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.ServerHttpRequest;

class PersonalDataAccessLogTest {

    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private final Logger logger = (Logger) LoggerFactory.getLogger(PersonalDataAccessLog.LOGGER);

    @BeforeEach
    void attach() {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void detach() {
        logger.detachAppender(appender);
    }

    private static SanctionedEntity record(String id, ListSource source, Set<RiskTopic> topics) {
        return new SanctionedEntity(
                id,
                EntityType.INDIVIDUAL,
                source,
                new NameInfo(
                        "Name " + id,
                        null,
                        null,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                Instant.EPOCH,
                topics,
                List.of());
    }

    @SuppressWarnings("unchecked")
    private static PersonalDataAccessLog advice(boolean enabled) {
        SieveProperties properties = mock(SieveProperties.class);
        when(properties.privacy()).thenReturn(new SieveProperties.PrivacyProperties(enabled, ""));
        ObjectProvider<SieveProperties> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(properties);
        return new PersonalDataAccessLog(provider);
    }

    private static ServerHttpRequest request() {
        ServerHttpRequest request = mock(ServerHttpRequest.class);
        when(request.getURI())
                .thenReturn(URI.create("http://localhost/api/v1/lists/WIKIDATA_PEP/entities"));
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-Sieve-Actor", "analyst");
        when(request.getHeaders()).thenReturn(headers);
        when(request.getRemoteAddress()).thenReturn(new InetSocketAddress("127.0.0.1", 5000));
        return request;
    }

    private static EntityPageDto page() {
        ScreeningMapper mapper = new ScreeningMapper();
        return new EntityPageDto(
                List.of(
                        mapper.toEntityDto(
                                record("wd-Q1", ListSource.WIKIDATA_PEP, Set.of(RiskTopic.PEP))),
                        mapper.toEntityDto(
                                record("wd-Q2", ListSource.WIKIDATA_PEP, Set.of(RiskTopic.RCA))),
                        mapper.toEntityDto(
                                record("36735", ListSource.OFAC_SDN, Set.of(RiskTopic.SANCTION)))),
                0,
                20,
                3,
                1);
    }

    @Test
    void shouldLogTheIdsOfPepAndRelativeRecordsOnly() {
        EntityPageDto body = page();
        Object written = advice(true).beforeBodyWrite(body, null, null, null, request(), null);

        assertThat(written).isSameAs(body);
        assertThat(appender.list)
                .singleElement()
                .satisfies(
                        e -> {
                            assertThat(e.getFormattedMessage())
                                    .contains(
                                            "path=/api/v1/lists/WIKIDATA_PEP/entities",
                                            "actor=analyst",
                                            "records=2")
                                    .contains("WIKIDATA_PEP/wd-Q1,WIKIDATA_PEP/wd-Q2")
                                    .doesNotContain("36735", "Name ");
                        });
    }

    @Test
    void shouldStayQuietWhenTurnedOff() {
        advice(false).beforeBodyWrite(page(), null, null, null, request(), null);
        assertThat(appender.list).isEmpty();
    }
}
