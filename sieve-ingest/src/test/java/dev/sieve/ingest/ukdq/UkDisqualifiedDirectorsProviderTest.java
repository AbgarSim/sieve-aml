package dev.sieve.ingest.ukdq;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class UkDisqualifiedDirectorsProviderTest {

    /** The register's markup, with made-up names. */
    private static final String PAGE =
            """
            <p class="govuk-body">Showing page 1 of 22</p>
            <table class="full-width-table" id="main-content">
              <caption class="govuk-visually-hidden">Register of disqualifications</caption>
              <tr>
                <th scope="col">Name <span class="govuk-visually-hidden">(of disqualified director)</span></th>
                <th scope="col">Date of birth</th>
                <th scope="col">Post Town</th>
              </tr>
              <tr>
                <td><a class="govuk-link" href="/disqualified-officers/natural/Ab12-cd_EF">Jane Mary EXAMPLE-SMITH</a></td>
                <td>23 July 1988</td>
                <td>Leicester</td>
              </tr>
              <tr>
                <td><a class="govuk-link" href="/disqualified-officers/natural/Gh34">Omar DE LA TEST</a></td>
                <td></td>
                <td>Not Available</td>
              </tr>
              <tr>
                <td><a class="govuk-link" href="/disqualified-officers/corporate/Ij56">EXAMPLE HOLDINGS LIMITED</a></td>
                <td></td>
                <td></td>
              </tr>
              <tr>
                <td><a class="govuk-link" href="/disqualified-officers/natural/Ab12-cd_EF">Jane Mary EXAMPLE-SMITH</a></td>
                <td>23 July 1988</td>
                <td>Leicester</td>
              </tr>
            </table>
            """;

    @Test
    void shouldReadEveryOfficerOnce() {
        List<SanctionedEntity> entities = UkDisqualifiedDirectorsProvider.parse(List.of(PAGE));

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("uk-dq-Ab12-cd_EF", "uk-dq-Gh34", "uk-dq-Ij56");
        assertThat(entities)
                .extracting(SanctionedEntity::entityType)
                .containsExactly(EntityType.INDIVIDUAL, EntityType.INDIVIDUAL, EntityType.COMPANY);
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource())
                                    .isEqualTo(ListSource.UK_DISQUALIFIED_DIRECTORS);
                            assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
                        });
    }

    @Test
    void shouldSplitSurnameAndReadBirthDateAndTown() {
        List<SanctionedEntity> entities = UkDisqualifiedDirectorsProvider.parse(List.of(PAGE));
        SanctionedEntity jane = entities.get(0);
        SanctionedEntity omar = entities.get(1);

        assertThat(jane.primaryName().givenName()).isEqualTo("Jane Mary");
        assertThat(jane.primaryName().familyName()).isEqualTo("EXAMPLE-SMITH");
        assertThat(jane.datesOfBirth()).containsExactly(LocalDate.of(1988, 7, 23));
        assertThat(jane.addresses().get(0).city()).isEqualTo("Leicester");
        assertThat(omar.primaryName().familyName()).isEqualTo("DE LA TEST");
        assertThat(omar.datesOfBirth()).isEmpty();
        assertThat(omar.addresses()).isEmpty();
    }

    @Test
    void shouldReadThePageCount() {
        assertThat(UkDisqualifiedDirectorsProvider.pageCount(PAGE)).isEqualTo(22);
        assertThat(UkDisqualifiedDirectorsProvider.pageCount("<p>nothing</p>")).isEqualTo(1);
    }
}
