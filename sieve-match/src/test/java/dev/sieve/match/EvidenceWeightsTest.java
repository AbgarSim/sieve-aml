package dev.sieve.match;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;

class EvidenceWeightsTest {

    @Test
    void shouldBeStandardWhenSpecIsBlank() {
        assertThat(EvidenceWeights.parse(" ")).isSameAs(EvidenceWeights.standard());
        assertThat(EvidenceWeights.standard().isStandard()).isTrue();
    }

    @Test
    void shouldReplaceOnlyNamedWeightsWhenParsed() {
        EvidenceWeights w =
                EvidenceWeights.parse("name=strict, dob-exact=0.5; COUNTRY_MISMATCH=0.2");

        assertThat(w.name()).isEqualTo("strict");
        assertThat(w.dobExact()).isEqualTo(0.5);
        assertThat(w.countryMismatch()).isEqualTo(0.2);
        assertThat(w.identifier()).isEqualTo(EvidenceWeights.standard().identifier());
        assertThat(w.isStandard()).isFalse();
    }

    @Test
    void shouldRejectUnknownWeightWhenBuilt() {
        assertThatThrownBy(() -> EvidenceWeights.of("x", Map.of("shoeSize", 0.1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("shoeSize");
    }

    @Test
    void shouldRejectWeightOutsideRangeWhenBuilt() {
        assertThatThrownBy(() -> EvidenceWeights.of("x", Map.of("dobExact", 1.5)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("dobExact");
        assertThatThrownBy(() -> EvidenceWeights.parse("dobExact=abc"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldListEveryWeightWhenAskedForValues() {
        assertThat(EvidenceWeights.standard().values())
                .hasSize(17)
                .containsEntry("identifierAlone", 0.95);
    }
}
