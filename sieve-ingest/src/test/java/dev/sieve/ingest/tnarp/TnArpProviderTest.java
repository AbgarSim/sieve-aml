package dev.sieve.ingest.tnarp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.List;
import org.junit.jupiter.api.Test;

class TnArpProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in = TnArpProviderTest.class.getResourceAsStream("/tn_arp_sample.json")) {
            return new Probe().parse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadEveryDeputyWhenTheHemicycleIsParsed() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "tn-arp-814",
                        "tn-arp-836",
                        "tn-arp-796",
                        "tn-arp-882",
                        "tn-arp-792",
                        "tn-arp-805",
                        "tn-arp-851",
                        "tn-arp-742");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void shouldKeepTheArabicNameWhenTheBlockIsIndented() throws Exception {
        SanctionedEntity d = sample().get(7);

        assertThat(d.primaryName().fullName()).isEqualTo("إبراهيم بودربالة");
        assertThat(d.primaryName().script()).isEqualTo(ScriptType.ARABIC);
        assertThat(d.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(d.nationalities()).containsExactly("TN");
        assertThat(d.remarks())
                .isEqualTo(
                        "Member of the Assembly of the Representatives of the People of Tunisia");
    }

    @Test
    void shouldFailWhenTheFragmentHasNoDeputies() {
        assertThatThrownBy(() -> TnArpProvider.parse("<div class=\"hemicycle-deputies\"></div>"))
                .isInstanceOf(ListIngestionException.class);
    }

    @Test
    void shouldFailWhenTheAnswerIsNotJson() {
        assertThatThrownBy(() -> new Probe().parse("<html>".getBytes()))
                .isInstanceOf(ListIngestionException.class);
    }

    /** Reaches the protected JSON parsing without a network call. */
    private static final class Probe {
        private final TnArpProvider provider =
                new TnArpProvider(URI.create("http://localhost/"), HttpClient.newHttpClient());

        List<SanctionedEntity> parse(byte[] body) throws ListIngestionException, IOException {
            return provider.parseResponse(body);
        }
    }
}
