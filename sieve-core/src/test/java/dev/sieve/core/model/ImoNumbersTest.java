package dev.sieve.core.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class ImoNumbersTest {

    @Test
    void shouldReadTheImoNumberWhereverTheListWritesIt() {
        assertThat(ImoNumbers.of(entity("AVAX", null, imo("IMO9058713"))))
                .containsExactly("9058713");
        assertThat(
                        ImoNumbers.of(
                                entity(
                                        "GOLDEN EAGLE",
                                        null,
                                        new Identifier(
                                                IdentifierType.REGISTRATION_NUMBER,
                                                "IMO 9255684",
                                                null,
                                                null))))
                .containsExactly("9255684");
        assertThat(ImoNumbers.of(entity("IMO 9058713 (\"AVAX\")", null)))
                .containsExactly("9058713");
        assertThat(ImoNumbers.of(entity("AVAX", "IMO: 9058713. Listed pursuant to 2146 (2014).")))
                .containsExactly("9058713");
        assertThat(ImoNumbers.of(entity("AVAX", "IMO number 9058713"))).containsExactly("9058713");
    }

    @Test
    void shouldIgnoreARemarkThatNamesSeveralShips() {
        assertThat(
                        ImoNumbers.of(
                                entity(
                                        "MG Flot LLC",
                                        "Registration number: IMO 6016988. One of its vessels is"
                                                + " the cargo ship Rasul Gamzatov (IMO 8861058).")))
                .isEmpty();
    }

    @Test
    void shouldFindNoneInARecordWithoutOne() {
        assertThat(ImoNumbers.of(entity("John Smith", "Born 1960"))).isEmpty();
    }

    private static Identifier imo(String value) {
        return new Identifier(IdentifierType.IMO_NUMBER, value, null, null);
    }

    private static SanctionedEntity entity(String name, String remarks, Identifier... ids) {
        return new SanctionedEntity(
                "x-1",
                EntityType.ENTITY,
                ListSource.UN_CONSOLIDATED,
                new NameInfo(name, null, null, null, null, NameType.PRIMARY, null, null),
                List.of(),
                List.of(),
                List.of(ids),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                remarks,
                List.of(),
                null,
                null);
    }
}
