package dev.sieve.ingest.ukpsc;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class PscControlTest {

    @Test
    void shouldCountMajorityHoldingsAndBoardAppointmentAsControl() {
        assertThat(new PscControl(List.of("ownership-of-shares-50-to-75-percent")).majority())
                .isTrue();
        assertThat(new PscControl(List.of("voting-rights-75-to-100-percent-as-trust")).majority())
                .isTrue();
        assertThat(new PscControl(List.of("right-to-appoint-and-remove-directors")).majority())
                .isTrue();
        assertThat(
                        new PscControl(
                                        List.of(
                                                "right-to-appoint-and-remove-members-limited-liability-partnership"))
                                .majority())
                .isTrue();
    }

    @Test
    void shouldNotCountMinorityHoldingsOrInfluenceAsControl() {
        assertThat(
                        new PscControl(
                                        List.of(
                                                "ownership-of-shares-25-to-50-percent",
                                                "significant-influence-or-control"))
                                .majority())
                .isFalse();
        assertThat(
                        new PscControl(
                                        List.of(
                                                "part-right-to-share-surplus-assets-75-to-100-percent"))
                                .majority())
                .isFalse();
    }

    @Test
    void shouldDescribeNaturesInPlainWords() {
        PscControl control =
                new PscControl(
                        List.of(
                                "ownership-of-shares-75-to-100-percent",
                                "voting-rights-50-to-75-percent-as-firm",
                                "right-to-appoint-and-remove-directors"));

        assertThat(control.describe())
                .isEqualTo(
                        "75% or more of shares, more than 50% of voting rights through a firm,"
                                + " appoints and removes the board");
        assertThat(control.share()).isEqualTo(75.0);
    }

    @Test
    void shouldDescribeOverseasEntityBands() {
        PscControl control =
                new PscControl(
                        List.of(
                                "ownership-of-shares-more-than-25-percent-registered-overseas-entity",
                                "right-to-appoint-and-remove-directors-registered-overseas-entity"));

        assertThat(control.majority()).isTrue();
        assertThat(control.describe())
                .isEqualTo("more than 25% of shares, appoints and removes the board");
        assertThat(control.share()).isEqualTo(25.0);
    }
}
