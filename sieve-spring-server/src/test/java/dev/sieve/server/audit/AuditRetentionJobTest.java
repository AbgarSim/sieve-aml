package dev.sieve.server.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import dev.sieve.server.config.SieveProperties;
import dev.sieve.store.audit.AuditTrail;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class AuditRetentionJobTest {

    private final AuditTrail trail = mock(AuditTrail.class);
    private final SieveProperties properties = mock(SieveProperties.class);
    private final AuditRetentionJob job = new AuditRetentionJob(trail, properties);

    @Test
    void shouldKeepEverythingWhenRetentionIsZero() {
        when(properties.audit()).thenReturn(new SieveProperties.AuditProperties("", 0, ""));

        assertThat(job.purge(Instant.now())).isZero();
        verifyNoInteractions(trail);
    }

    @Test
    void shouldPurgeRecordsOlderThanTheRetentionPeriod() {
        when(properties.audit()).thenReturn(new SieveProperties.AuditProperties("", 1825, ""));
        when(trail.purgeRecordedBefore(any())).thenReturn(7L);

        assertThat(job.purge(Instant.parse("2026-12-13T00:00:00Z"))).isEqualTo(7);
        verify(trail).purgeRecordedBefore(Instant.parse("2021-12-14T00:00:00Z"));
    }
}
