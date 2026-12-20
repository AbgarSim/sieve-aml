package dev.sieve.ingest.aecabinet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class AeCabinetProviderTest {

    private static String page(String name) throws Exception {
        try (InputStream in = AeCabinetProviderTest.class.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<SanctionedEntity> sample() throws Exception {
        return AeCabinetProvider.parse(
                List.of(page("/ae_cabinet_page1.html"), page("/ae_cabinet_page3.html")));
    }

    @Test
    void shouldReadEveryPageWhenTheListIsPaged() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "ae-cabinet-his-highness-sheikh-mohammed-bin-rashid-al-maktoum",
                        "ae-cabinet-lieutenant-general-his-highness-sheikh-saif-bin-zayed-al-nahyan",
                        "ae-cabinet-his-excellency-sheikh-nahayan-bin-mabarak-al-nahayan",
                        "ae-cabinet-her-excellency-sana-bint-mohamed-suhail",
                        "ae-cabinet-his-excellency-mohamed-bin-mubarak-fadhel-al-mazrouei");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("AE"));
    }

    @Test
    void shouldKeepHonorificsApartAndGiveTheOfficeWhenAMemberIsRead() throws Exception {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().fullName()).isEqualTo("Sheikh Mohammed Bin Rashid Al Maktoum");
        assertThat(m.primaryName().title()).isEqualTo("His Highness");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the Cabinet of the United Arab Emirates: UAE Vice President,"
                                + " Prime Minister of the UAE and Ruler of Dubai");
    }

    @Test
    void shouldStripStackedAndCapitalisedHonorificsWhenTheyAppear() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(1).primaryName().fullName())
                .isEqualTo("Sheikh Saif bin Zayed Al Nahyan");
        assertThat(entities.get(1).primaryName().title())
                .isEqualTo("Lieutenant General His Highness");
        assertThat(entities.get(2).primaryName().fullName())
                .isEqualTo("SHEIKH NAHAYAN BIN MABARAK AL NAHAYAN");
        assertThat(entities.get(3).primaryName().title()).isEqualTo("Her Excellency");
    }

    @Test
    void shouldFailWhenNoPageHasMembers() {
        assertThatThrownBy(() -> AeCabinetProvider.parse(List.of("<html></html>")))
                .isInstanceOf(ListIngestionException.class);
    }
}
