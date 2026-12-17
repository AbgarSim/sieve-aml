package dev.sieve.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.model.ListSource;
import java.net.URI;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ProviderRegistryTest {

    @Test
    void shouldLoadEveryListExceptUkraineWhenNothingIsSwitchedOff() {
        Set<ListSource> expected = EnumSet.allOf(ListSource.class);
        if (System.getenv(ProviderRegistry.NSDC_API_KEY_ENV) == null
                || System.getenv(ProviderRegistry.NSDC_API_KEY_ENV).isBlank()) {
            expected.remove(ListSource.UA_NSDC);
        }

        assertThat(ProviderRegistry.select(Map.of(), Map.of(), true))
                .extracting(ListProvider::source)
                .containsExactlyInAnyOrderElementsOf(expected);
    }

    @Test
    void shouldLeaveOutListsSwitchedOff() {
        assertThat(
                        ProviderRegistry.select(
                                Map.of(ListSource.OFAC_SDN, false, ListSource.UK_HMT, false),
                                Map.of(),
                                true))
                .extracting(ListProvider::source)
                .doesNotContain(ListSource.OFAC_SDN, ListSource.UK_HMT)
                .contains(ListSource.EU_CONSOLIDATED, ListSource.CA_CONSOLIDATED);
    }

    @Test
    void shouldLoadOnlyNamedListsWhenOthersAreOff() {
        assertThat(
                        ProviderRegistry.select(
                                Map.of(
                                        ListSource.OFAC_SDN,
                                        true,
                                        ListSource.UN_CONSOLIDATED,
                                        true,
                                        ListSource.EU_CONSOLIDATED,
                                        false),
                                Map.of(),
                                false))
                .extracting(ListProvider::source)
                .containsExactly(ListSource.OFAC_SDN, ListSource.UN_CONSOLIDATED);
    }

    @Test
    void shouldCreateProviderForSameListWhenUrlIsGiven() {
        URI mirror = URI.create("https://mirror.example/sdn.xml");
        for (ListSource source : ListSource.values()) {
            ProviderRegistry.withUrl(source, mirror)
                    .ifPresent(provider -> assertThat(provider.source()).isEqualTo(source));
        }
        assertThat(Arrays.stream(ListSource.values()).filter(ProviderRegistry::acceptsUrl).count())
                .isGreaterThanOrEqualTo(4);
        assertThat(ProviderRegistry.acceptsUrl(ListSource.OFAC_SDN)).isTrue();
        assertThat(ProviderRegistry.acceptsUrl(ListSource.WIKIDATA_PEP)).isFalse();
    }
}
