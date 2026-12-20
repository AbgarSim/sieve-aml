package dev.sieve.ingest.kzkurultai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class KzKurultaiProviderTest {

    // Six of the 145 deputies of the real English and Russian answers (read 2026-12-20); e-mail,
    // telephone, social media and photo fields set to null, party and committee descriptions cut.
    private static byte[] resource(String name) throws IOException {
        try (InputStream in = KzKurultaiProviderTest.class.getResourceAsStream(name)) {
            return in.readAllBytes();
        }
    }

    private static List<SanctionedEntity> sample() throws Exception {
        return KzKurultaiProvider.parse(
                resource("/kz_kurultai_sample.json"), resource("/kz_kurultai_ru_sample.json"));
    }

    @Test
    void shouldReadEveryActiveDeputyWhenBothAnswersArePresent() throws Exception {
        assertThat(sample())
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "kz-kurultai-63",
                        "kz-kurultai-54",
                        "kz-kurultai-33",
                        "kz-kurultai-39",
                        "kz-kurultai-139",
                        "kz-kurultai-121");
        assertThat(sample()).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void shouldMapTheDeputyWhenTheRecordIsComplete() throws Exception {
        SanctionedEntity e = sample().get(3);

        assertThat(e.primaryName().fullName()).isEqualTo("Darkhan Akhmediyev");
        assertThat(e.primaryName().givenName()).isEqualTo("Darkhan");
        assertThat(e.primaryName().familyName()).isEqualTo("Akhmediyev");
        assertThat(e.nationalities()).containsExactly("KZ");
        assertThat(e.remarks())
                .isEqualTo(
                        "Deputy of the Kurultai of Kazakhstan; Chairman of the Committee;"
                                + " committee: Committee on Digitalization, Innovation and Science;"
                                + " party: \"Adilet\" Party; region: Karaganda region");
    }

    @Test
    void shouldAddTheCyrillicNameWhenTheRussianAnswerHasTheDeputy() throws Exception {
        NameInfo alias = sample().get(0).aliases().get(0);

        assertThat(alias.fullName()).isEqualTo("Дәдебай Айбек Арқабайұлы");
        assertThat(alias.middleName()).isEqualTo("Арқабайұлы");
        assertThat(alias.script()).isEqualTo(ScriptType.CYRILLIC);
    }

    @Test
    void shouldReadTheEnglishAnswerAloneWhenTheRussianOneIsMissing() throws Exception {
        List<SanctionedEntity> entities =
                KzKurultaiProvider.parse(resource("/kz_kurultai_sample.json"), new byte[0]);

        assertThat(entities).hasSize(6).allSatisfy(e -> assertThat(e.aliases()).isEmpty());
    }

    @Test
    void shouldSkipADeputyWhenMarkedInactive() throws Exception {
        String answer =
                "[{\"id\":1,\"first_name\":\"A\",\"last_name\":\"B\",\"is_active\":false},"
                        + "{\"id\":2,\"first_name\":\"C\",\"last_name\":\"D\",\"is_active\":true}]";

        assertThat(KzKurultaiProvider.parse(answer.getBytes(StandardCharsets.UTF_8), new byte[0]))
                .extracting(SanctionedEntity::id)
                .containsExactly("kz-kurultai-2");
    }

    @Test
    void shouldFailWhenTheAnswerIsEmpty() {
        assertThatThrownBy(
                        () ->
                                KzKurultaiProvider.parse(
                                        "[]".getBytes(StandardCharsets.UTF_8), new byte[0]))
                .isInstanceOf(ListIngestionException.class);
    }
}
