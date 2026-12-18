package dev.sieve.ingest.fr;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.ingest.fr.FrElectedOfficialsProvider.Mandate;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FrElectedOfficialsProviderTest {

    private static String read(String name) throws IOException {
        try (InputStream in =
                FrElectedOfficialsProviderTest.class.getResourceAsStream("/fr_elus/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Map<Mandate, String> files() throws IOException {
        Map<Mandate, String> files = new LinkedHashMap<>();
        files.put(Mandate.DEPUTY, read("elus-depute-dep.csv"));
        files.put(Mandate.SENATOR, read("elus-senateur-sen.csv"));
        files.put(Mandate.MEP, read("elus-representant-parlement-europeen-rpe.csv"));
        files.put(Mandate.REGIONAL, read("elus-conseiller-regional-cr.csv"));
        files.put(Mandate.DEPARTMENTAL, read("elus-conseiller-departemental-cd.csv"));
        files.put(Mandate.ASSEMBLY, read("elus-membre-dune-assemblee-ma.csv"));
        files.put(Mandate.MAYOR, read("elus-maire-mai.csv"));
        return files;
    }

    private static SanctionedEntity find(List<SanctionedEntity> entities, String name) {
        return entities.stream()
                .filter(e -> e.primaryName().fullName().equals(name))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void picksTheMandateFilesFromTheDataset() throws IOException {
        Map<Mandate, URI> urls =
                FrElectedOfficialsProvider.resources(
                        new ObjectMapper().readTree(read("dataset.json")));

        assertThat(urls).containsOnlyKeys(Mandate.values());
        assertThat(urls.get(Mandate.MAYOR).toString()).endsWith("elus-maire-mai.csv");
        assertThat(urls.get(Mandate.ASSEMBLY).toString())
                .endsWith("elus-membre-dune-assemblee-ma.csv");
    }

    @Test
    void readsEveryFile() throws IOException {
        List<SanctionedEntity> entities = FrElectedOfficialsProvider.parse(files());

        assertThat(entities).hasSize(21);
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsADeputy() throws IOException {
        SanctionedEntity breton = find(FrElectedOfficialsProvider.parse(files()), "Xavier BRETON");

        assertThat(breton.id()).startsWith("fr-elu-");
        assertThat(breton.primaryName().familyName()).isEqualTo("BRETON");
        assertThat(breton.datesOfBirth()).containsExactly(LocalDate.of(1962, 11, 25));
        assertThat(breton.gender()).isEqualTo(Gender.MALE);
        assertThat(breton.nationalities()).containsExactly("FR");
        assertThat(breton.remarks())
                .isEqualTo("Member of the National Assembly (député), 1Ère Circonscription (Ain)");
        assertThat(breton.programs())
                .extracting(SanctionsProgram::code)
                .containsExactly("FR-DEPUTE");
    }

    @Test
    void keepsTheFunctionOfACouncillor() throws IOException {
        SanctionedEntity bardail = find(FrElectedOfficialsProvider.parse(files()), "Jean BARDAIL");

        assertThat(bardail.remarks())
                .isEqualTo(
                        "Regional councillor (conseiller régional), Guadeloupe"
                                + " (3ème Vice-président du conseil régional)");
    }

    @Test
    void mergesThePeopleWhoHoldSeveralMandates() {
        String cd =
                "Code du département;Libellé du département;Code du canton;Libellé du canton;"
                        + "Nom de l'élu;Prénom de l'élu;Code sexe;Date de naissance;"
                        + "Date de début du mandat\r\n"
                        + "01;Ain;0101;Ambérieu-En-Bugey;FABRE;Daniel;M;1961-09-07;2021-07-01\r\n";
        String mai =
                "Code du département;Libellé du département;Code de la commune;"
                        + "Libellé de la commune;Nom de l'élu;Prénom de l'élu;Code sexe;"
                        + "Date de naissance;Date de début du mandat\r\n"
                        + "01;Ain;01004;Ambérieu-En-Bugey;FABRE;Daniel;M;1961-09-07;2026-03-15\r\n"
                        + "02;Aisne;02001;Abbécourt;FABRE;Daniel;M;1970-01-01;2026-03-15\r\n";
        Map<Mandate, String> files = new LinkedHashMap<>();
        files.put(Mandate.DEPARTMENTAL, cd);
        files.put(Mandate.MAYOR, mai);

        List<SanctionedEntity> entities = FrElectedOfficialsProvider.parse(files);

        assertThat(entities).hasSize(2);
        SanctionedEntity fabre = entities.get(0);
        assertThat(fabre.programs())
                .extracting(SanctionsProgram::code)
                .containsExactly("FR-CONSEIL-DEPARTEMENTAL", "FR-MAIRE");
        assertThat(fabre.remarks()).contains("; Mayor (maire), Ambérieu-En-Bugey (Ain)");
        assertThat(entities.get(1).id()).isNotEqualTo(fabre.id());
    }

    @Test
    void failsWhenTheColumnsChange() {
        assertThatThrownBy(
                        () ->
                                FrElectedOfficialsProvider.parse(
                                        Map.of(Mandate.MAYOR, "a;b\r\n1;2\r\n")))
                .isInstanceOf(ListIngestionException.class);
    }
}
