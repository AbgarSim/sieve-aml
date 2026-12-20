package dev.sieve.cli;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.sieve.core.model.ListSource;
import org.junit.jupiter.api.Test;

class CliContextTest {

    @Test
    void providersShouldIncludeMultipleLists() {
        var providers = CliContext.instance().providers();

        assertTrue(providers.size() > 1, "CLI should register multiple list providers");

        assertTrue(
                providers.stream().anyMatch(provider -> provider.source() == ListSource.OFAC_SDN),
                "CLI should include OFAC SDN");

        assertTrue(
                providers.stream().anyMatch(provider -> provider.source() != ListSource.OFAC_SDN),
                "CLI should include providers other than OFAC SDN");

        if (System.getenv("SIEVE_NSDC_API_KEY") == null) {
            assertFalse(
                    providers.stream().anyMatch(provider -> provider.source() == ListSource.UA_NSDC),
                    "CLI should exclude Ukraine NSDC when its API key is missing");
        }
    }
}
