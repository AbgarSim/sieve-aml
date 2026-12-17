package dev.sieve.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.model.ListSource;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.support.CronExpression;

class ListRefreshScheduleTest {

    private static final List<ListSource> LISTS =
            List.of(ListSource.OFAC_SDN, ListSource.UN_CONSOLIDATED);

    @Test
    void shouldRefreshAt2AmWhenNothingIsSet() {
        Map<ListSource, CronExpression> crons = ListRefreshSchedule.schedules(LISTS, name -> null);
        assertThat(crons).hasSize(2);
        assertThat(crons.get(ListSource.OFAC_SDN).toString()).isEqualTo("0 0 2 * * *");
    }

    @Test
    void shouldTakeAListsOwnScheduleBeforeTheShared() {
        Map<String, String> env =
                Map.of(
                        "SIEVE_REFRESH_CRON", "0 0 4 * * *",
                        "SIEVE_REFRESH_CRON_OFAC_SDN", "0 0 */6 * * *");
        Map<ListSource, CronExpression> crons = ListRefreshSchedule.schedules(LISTS, env::get);
        assertThat(crons.get(ListSource.OFAC_SDN).toString()).isEqualTo("0 0 */6 * * *");
        assertThat(crons.get(ListSource.UN_CONSOLIDATED).toString()).isEqualTo("0 0 4 * * *");
    }

    @Test
    void shouldRefuseABadExpression() {
        assertThatThrownBy(
                        () ->
                                ListRefreshSchedule.schedules(
                                        LISTS,
                                        name -> name.equals("SIEVE_REFRESH_CRON") ? "daily" : null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("OFAC_SDN");
    }
}
