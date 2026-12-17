package dev.sieve.server.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.sieve.core.model.ListSource;
import dev.sieve.ingest.ListProvider;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ListProvidersTest {

    private final SieveConfiguration configuration = new SieveConfiguration();

    private static SieveProperties withLists(Map<String, SieveProperties.ListProperties> lists) {
        SieveProperties properties = mock(SieveProperties.class);
        when(properties.lists()).thenReturn(lists);
        return properties;
    }

    @Test
    void shouldLoadEveryListLikeTheVertxServerWhenNothingIsSwitchedOff() {
        List<ListProvider> providers =
                configuration.listProviders(
                        withLists(
                                Map.of(
                                        "eu-consolidated",
                                        new SieveProperties.ListProperties(true, null, null))),
                        true);

        assertThat(providers)
                .extracting(ListProvider::source)
                .contains(
                        ListSource.OFAC_SDN,
                        ListSource.EU_CONSOLIDATED,
                        ListSource.CA_CONSOLIDATED,
                        ListSource.WIKIDATA_PEP,
                        ListSource.IL_NBCTF_CRYPTO)
                .hasSizeGreaterThanOrEqualTo(ListSource.values().length - 1);
    }

    @Test
    void shouldLeaveOutListSwitchedOffInConfiguration() {
        List<ListProvider> providers =
                configuration.listProviders(
                        withLists(
                                Map.of(
                                        "ofac-sdn",
                                        new SieveProperties.ListProperties(false, null, null))),
                        true);

        assertThat(providers).extracting(ListProvider::source).doesNotContain(ListSource.OFAC_SDN);
    }

    @Test
    void shouldLoadOnlyConfiguredListsWhenLoadAllListsIsOff() {
        List<ListProvider> providers =
                configuration.listProviders(
                        withLists(
                                Map.of(
                                        "ofac-sdn",
                                        new SieveProperties.ListProperties(
                                                true, "https://mirror.example/sdn.xml", null),
                                        "uk-hmt",
                                        new SieveProperties.ListProperties(false, null, null))),
                        false);

        assertThat(providers).extracting(ListProvider::source).containsExactly(ListSource.OFAC_SDN);
    }
}
