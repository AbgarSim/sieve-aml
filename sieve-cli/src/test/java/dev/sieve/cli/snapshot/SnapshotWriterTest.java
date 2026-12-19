package dev.sieve.cli.snapshot;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.geo.CountryNormalizer;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityImage;
import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.LinkKind;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.Relation;
import dev.sieve.core.model.RelationType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.ingest.ListMetadata;
import dev.sieve.ingest.ListProvider;
import dev.sieve.match.dedup.SimilarityDeduplicator;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SnapshotWriterTest {

    private static final Instant NOW = Instant.parse("2026-10-02T03:00:00Z");

    private final ObjectMapper mapper = new ObjectMapper();

    @TempDir Path out;

    @Test
    void shouldWriteAggregatesShardsAndIndexWhenListsLoad() throws IOException {
        write(fetch(Set.of()), NOW);

        JsonNode overview = read("overview.json");
        assertThat(overview.get("formatVersion").asInt()).isEqualTo(1);
        assertThat(overview.get("generatedAt").asText()).isEqualTo("2026-10-02T03:00:00Z");
        assertThat(overview.get("commit").asText()).isEqualTo("abc123");
        assertThat(overview.get("totalEntities").asInt()).isEqualTo(3);
        assertThat(overview.get("sourcesLoaded").asInt()).isEqualTo(2);
        assertThat(overview.get("sourcesTotal").asInt()).isEqualTo(ListSource.values().length);

        JsonNode countries = read("countries.json").get("countries");
        assertThat(countries.get("RU").get("entities").asInt()).isEqualTo(2);
        assertThat(countries.get("RU").get("name").asText()).isEqualTo("Russia");
        assertThat(countries.get("RU").get("bySource").get("UN_CONSOLIDATED").asInt()).isEqualTo(1);

        assertThat(Files.exists(out.resolve("entities/OFAC_SDN/0.json"))).isTrue();
        assertThat(Files.exists(out.resolve("entities/OFAC_SDN/1.json"))).isFalse();
        JsonNode shard = read("entities/OFAC_SDN/0.json");
        assertThat(shard).hasSize(2);
        assertThat(shard.get(0).get("primaryName").get("fullName").asText())
                .isEqualTo("Ivan Petrov");

        JsonNode entries = read("search-index.json").get("entries");
        assertThat(entries).hasSize(3);
        assertThat(entries.get(0).get("k").asText()).isEqualTo("OFAC_SDN/1");
        assertThat(entries.get(0).get("t").asText()).isEqualTo("I");
        assertThat(entries.get(0).get("c").get(0).asText()).isEqualTo("RU");
        assertThat(entries.get(0).get("f").asInt()).isZero();
    }

    @Test
    void shouldKeepEntitiesApartWhenIdsRepeatAcrossLists() throws IOException {
        write(fetch(Set.of()), NOW);

        JsonNode entries = read("search-index.json").get("entries");
        assertThat(entries)
                .extracting(e -> e.get("k").asText())
                .containsExactlyInAnyOrder("OFAC_SDN/1", "OFAC_SDN/2", "UN_CONSOLIDATED/1");
    }

    @Test
    void shouldReportStatusOfEveryListWhenSomeFailOrNeedKeys() throws IOException {
        write(fetch(Set.of()), NOW);

        JsonNode sources = read("sources.json").get("sources");
        assertThat(sources).hasSize(ListSource.values().length);
        assertThat(status(sources, "OFAC_SDN")).isEqualTo("LOADED");
        assertThat(status(sources, "UK_HMT")).isEqualTo("FAILED");
        assertThat(row(sources, "UK_HMT").get("error").asText()).isEqualTo("HTTP 403");
        assertThat(status(sources, "UA_NSDC")).isEqualTo("NEEDS_KEY");
        assertThat(status(sources, "JP_MOF")).isEqualTo("SKIPPED");
        assertThat(row(sources, "OFAC_SDN").get("authority").asText())
                .contains("Foreign Assets Control");
        assertThat(row(sources, "OFAC_SDN").get("listUri").asText())
                .isEqualTo("https://example.test/OFAC_SDN");
        assertThat(row(sources, "OFAC_SDN").get("completeness").get("withNationality").asInt())
                .isEqualTo(1);
    }

    @Test
    void shouldCountPepsWithoutPublishingTheirRecords() throws IOException {
        SanctionedEntity pep =
                new SanctionedEntity(
                        "wd-Q1",
                        EntityType.INDIVIDUAL,
                        ListSource.WIKIDATA_PEP,
                        new NameInfo(
                                "Jane Minister",
                                null,
                                null,
                                null,
                                null,
                                NameType.PRIMARY,
                                null,
                                null),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of("DE"),
                        List.of(),
                        List.of(),
                        List.of(),
                        null,
                        List.of(
                                new SanctionsProgram(
                                        "Minister", "PEP tier 1", ListSource.WIKIDATA_PEP)),
                        null,
                        NOW,
                        Set.of(RiskTopic.PEP),
                        List.of());
        SanctionedEntity relative =
                new SanctionedEntity(
                        "wd-Q2",
                        EntityType.INDIVIDUAL,
                        ListSource.WIKIDATA_PEP,
                        new NameInfo(
                                "John Minister",
                                null,
                                null,
                                null,
                                null,
                                NameType.PRIMARY,
                                null,
                                null),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of("DE"),
                        List.of(),
                        List.of(),
                        List.of(),
                        null,
                        List.of(
                                new SanctionsProgram(
                                        "spouse of Jane Minister",
                                        "RCA tier 1",
                                        ListSource.WIKIDATA_PEP)),
                        null,
                        NOW,
                        Set.of(RiskTopic.RCA),
                        List.of(Relation.of(RelationType.FAMILY, "wd-Q1")));
        List<FetchedSource> fetched = new ArrayList<>(fetch(Set.of()));
        fetched.removeIf(f -> f.source() == ListSource.WIKIDATA_PEP);
        fetched.add(
                new FetchedSource(
                        ListSource.WIKIDATA_PEP,
                        FetchedSource.Status.LOADED,
                        List.of(pep, relative),
                        Optional.empty(),
                        Duration.ZERO,
                        Optional.empty()));
        write(fetched, NOW);

        JsonNode overview = read("overview.json");
        assertThat(overview.get("totalEntities").asInt()).isEqualTo(3);
        assertThat(overview.get("byTopic").get("PEP").asInt()).isEqualTo(1);
        assertThat(overview.get("byTopic").get("RCA").asInt()).isEqualTo(1);
        assertThat(overview.get("byTopic").get("SANCTION").asInt()).isEqualTo(3);
        assertThat(read("countries.json").get("countries").has("DE")).isFalse();
        assertThat(read("history.json").get(0).get("bySource").get("WIKIDATA_PEP").asInt())
                .isEqualTo(2);
        JsonNode pepRow = row(read("sources.json").get("sources"), "WIKIDATA_PEP");
        assertThat(pepRow.get("entities").asInt()).isEqualTo(2);
        assertThat(pepRow.get("published").asInt()).isZero();
        assertThat(pepRow.get("byTopic").get("PEP").asInt()).isEqualTo(1);
        assertThat(pepRow.get("byTopic").get("RCA").asInt()).isEqualTo(1);
        assertThat(row(read("sources.json").get("sources"), "OFAC_SDN").get("published").asInt())
                .isEqualTo(2);
        assertThat(Files.exists(out.resolve("entities/WIKIDATA_PEP"))).isFalse();
        assertThat(read("search-index.json").get("entries"))
                .extracting(e -> e.get("s").asText())
                .doesNotContain("WIKIDATA_PEP");
        // The relative's link to the politically exposed person is not published either
        JsonNode relations = read("relations.json");
        assertThat(relations.path("stats").path("edges").asInt(-1)).isZero();
        assertThat(relations.path("edges")).isEmpty();
    }

    @Test
    void shouldCarryBirthDatesIdentifiersAddressesAndGenderInSearchIndex() throws IOException {
        SanctionedEntity person =
                new SanctionedEntity(
                        "un-9",
                        EntityType.INDIVIDUAL,
                        ListSource.UN_CONSOLIDATED,
                        new NameInfo(
                                "Olga Ivanova",
                                null,
                                null,
                                null,
                                null,
                                NameType.PRIMARY,
                                null,
                                null),
                        List.of(),
                        List.of(
                                new dev.sieve.core.model.Address(
                                        "Tverskaya 7", "Moscow", null, null, "Russia", null)),
                        List.of(
                                new dev.sieve.core.model.Identifier(
                                        dev.sieve.core.model.IdentifierType.PASSPORT,
                                        "ab-123 456",
                                        "RU",
                                        null)),
                        List.of("RU"),
                        List.of(),
                        List.of(java.time.LocalDate.of(1970, 5, 12)),
                        List.of("Leningrad"),
                        dev.sieve.core.model.Gender.FEMALE,
                        null,
                        null,
                        null,
                        null,
                        List.of(),
                        null,
                        NOW,
                        Set.of(RiskTopic.SANCTION),
                        List.of(),
                        List.of());
        List<FetchedSource> fetched = new ArrayList<>(fetch(Set.of()));
        fetched.removeIf(f -> f.source() == ListSource.UN_CONSOLIDATED);
        fetched.add(
                new FetchedSource(
                        ListSource.UN_CONSOLIDATED,
                        FetchedSource.Status.LOADED,
                        List.of(person),
                        Optional.empty(),
                        Duration.ZERO,
                        Optional.empty()));
        write(fetched, NOW);

        JsonNode entry = null;
        for (JsonNode e : read("search-index.json").get("entries")) {
            if (e.get("k").asText().equals("UN_CONSOLIDATED/un-9")) {
                entry = e;
            }
        }
        assertThat(entry).isNotNull();
        assertThat(entry.get("b").get(0).asText()).isEqualTo("1970-05-12");
        assertThat(entry.get("pb").get(0).asText()).isEqualTo("Leningrad");
        assertThat(entry.get("i").get(0).asText()).isEqualTo("AB123456");
        assertThat(entry.get("ad").get(0).asText()).isEqualTo("Tverskaya 7, Moscow, Russia");
        assertThat(entry.get("x").asText()).isEqualTo("F");
        // Records without these facts carry none of the keys
        JsonNode first = read("search-index.json").get("entries").get(0);
        assertThat(first.has("x")).isFalse();
    }

    @Test
    void shouldGroupTheRecordsOfOneEntityAcrossLists() throws IOException {
        List<FetchedSource> fetched = new ArrayList<>(fetch(Set.of()));
        fetched.removeIf(f -> f.source() == ListSource.UN_CONSOLIDATED);
        fetched.add(
                new FetchedSource(
                        ListSource.UN_CONSOLIDATED,
                        FetchedSource.Status.LOADED,
                        List.of(
                                entity("7", ListSource.UN_CONSOLIDATED, "PETROV, Ivan", "RU"),
                                entity("8", ListSource.UN_CONSOLIDATED, "Petr Ivanov", "RU")),
                        Optional.empty(),
                        Duration.ZERO,
                        Optional.empty()));
        write(fetched, NOW);

        JsonNode entries = read("search-index.json").get("entries");
        assertThat(entries).hasSize(4);
        assertThat(entry(entries, "OFAC_SDN/1").get("g").asText()).isEqualTo("OFAC_SDN/1");
        assertThat(entry(entries, "UN_CONSOLIDATED/7").get("g").asText()).isEqualTo("OFAC_SDN/1");
        assertThat(entry(entries, "UN_CONSOLIDATED/8").has("g")).isFalse();
        assertThat(entry(entries, "OFAC_SDN/2").has("g")).isFalse();

        JsonNode dedup = read("overview.json").get("dedup");
        assertThat(dedup.get("distinctEntities").asInt()).isEqualTo(3);
        assertThat(dedup.get("onSeveralLists").asInt()).isEqualTo(1);
        JsonNode sources = read("sources.json").get("sources");
        assertThat(row(sources, "OFAC_SDN").get("onOtherLists").asInt()).isEqualTo(1);
        assertThat(row(sources, "UN_CONSOLIDATED").get("onOtherLists").asInt()).isEqualTo(1);
        assertThat(read("history.json").get(0).get("distinctEntities").asInt()).isEqualTo(3);
    }

    @Test
    void shouldResolveRelationTargetsAndListIncomingLinksWhenTargetsArePublished()
            throws IOException {
        SanctionedEntity owner =
                entity("1", ListSource.OFAC_SDN, "Ivan Petrov", "Russia")
                        .withRelations(
                                List.of(
                                        new Relation(
                                                RelationType.OWNERSHIP,
                                                "2",
                                                "owner",
                                                51.0,
                                                null,
                                                null),
                                        Relation.of(RelationType.ASSOCIATE, "un-9"),
                                        Relation.of(RelationType.FAMILY, "missing")));
        SanctionedEntity company = entity("2", ListSource.OFAC_SDN, "Acme Ltd", null);
        SanctionedEntity associate =
                entity("un-9", ListSource.UN_CONSOLIDATED, "Oleg Sidorov", "RU");
        write(
                List.of(
                        loaded(ListSource.OFAC_SDN, owner, company),
                        loaded(ListSource.UN_CONSOLIDATED, associate)),
                NOW);

        JsonNode shard = read("entities/OFAC_SDN/0.json");
        JsonNode relations = shard.get(0).get("relations");
        assertThat(relations.get(0).get("targetKey").asText()).isEqualTo("OFAC_SDN/2");
        assertThat(relations.get(1).get("targetKey").asText()).isEqualTo("UN_CONSOLIDATED/un-9");
        assertThat(relations.get(2).has("targetKey")).isFalse();
        JsonNode incoming = shard.get(1).get("linkedFrom");
        assertThat(incoming).hasSize(1);
        assertThat(incoming.get(0).get("key").asText()).isEqualTo("OFAC_SDN/1");
        assertThat(incoming.get(0).get("type").asText()).isEqualTo("OWNERSHIP");
        assertThat(incoming.get(0).get("sharePercentage").asDouble()).isEqualTo(51.0);
        assertThat(
                        read("entities/UN_CONSOLIDATED/0.json")
                                .get(0)
                                .get("linkedFrom")
                                .get(0)
                                .get("key")
                                .asText())
                .isEqualTo("OFAC_SDN/1");
    }

    @Test
    void shouldIndexTopicsOnlyWhenARecordIsMoreThanSanctioned() throws IOException {
        SanctionedEntity wanted =
                new SanctionedEntity(
                        "w1",
                        EntityType.INDIVIDUAL,
                        ListSource.US_FBI_WANTED,
                        new NameInfo(
                                "John Roe", null, null, null, null, NameType.PRIMARY, null, null),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        null,
                        List.of(),
                        null,
                        null,
                        Set.of(RiskTopic.WANTED, RiskTopic.CRIME),
                        List.of(),
                        List.of());
        write(
                List.of(
                        loaded(
                                ListSource.OFAC_SDN,
                                entity("1", ListSource.OFAC_SDN, "Ivan Petrov", "Russia")),
                        loaded(ListSource.US_FBI_WANTED, wanted)),
                NOW);

        JsonNode entries = read("search-index.json").get("entries");
        assertThat(entry(entries, "OFAC_SDN/1").has("o")).isFalse();
        assertThat(entry(entries, "US_FBI_WANTED/w1").get("o"))
                .extracting(JsonNode::asText)
                .containsExactly("CRIME", "WANTED");
        assertThat(read("entities/US_FBI_WANTED/0.json").get(0).get("topics"))
                .extracting(JsonNode::asText)
                .containsExactly("CRIME", "WANTED");
        assertThat(
                        row(read("sources.json").get("sources"), "US_FBI_WANTED")
                                .get("description")
                                .asText())
                .contains("FBI");
    }

    @Test
    void shouldKeepFirstSeenAndMoveLastChangeOnlyWhenARecordChanges() throws IOException {
        SanctionedEntity before = entity("1", ListSource.OFAC_SDN, "Ivan Petrov", "Russia");
        SanctionedEntity same = entity("2", ListSource.OFAC_SDN, "Acme Ltd", null);
        SanctionedEntity elsewhere = entity("u1", ListSource.UN_CONSOLIDATED, "Oleg Sidorov", "RU");
        write(
                List.of(
                        loaded(ListSource.OFAC_SDN, before, same),
                        loaded(ListSource.UN_CONSOLIDATED, elsewhere)),
                Instant.parse("2026-10-01T03:00:00Z"));

        SanctionedEntity after = entity("1", ListSource.OFAC_SDN, "Ivan Petrov", "Belarus");
        SanctionedEntity added = entity("3", ListSource.OFAC_SDN, "Oleg Ivanov", "RU");
        List<FetchedSource> tonight = new ArrayList<>();
        tonight.add(loaded(ListSource.OFAC_SDN, after, same, added));
        tonight.add(
                new FetchedSource(
                        ListSource.UN_CONSOLIDATED,
                        FetchedSource.Status.FAILED,
                        List.of(),
                        Optional.empty(),
                        Duration.ZERO,
                        Optional.of("HTTP 503")));
        write(tonight, NOW);

        JsonNode shard = read("entities/OFAC_SDN/0.json");
        assertThat(shard.get(0).get("firstSeen").asText()).isEqualTo("2026-10-01");
        assertThat(shard.get(0).get("lastChange").asText()).isEqualTo("2026-10-02");
        assertThat(shard.get(0).get("lastSeen").asText()).isEqualTo("2026-10-02");
        assertThat(shard.get(1).get("firstSeen").asText()).isEqualTo("2026-10-01");
        assertThat(shard.get(1).get("lastChange").asText()).isEqualTo("2026-10-01");
        JsonNode third = read("entities/OFAC_SDN/1.json").get(0);
        assertThat(third.get("firstSeen").asText()).isEqualTo("2026-10-02");
        JsonNode records = read("seen.json").get("records");
        assertThat(records.get("UN_CONSOLIDATED/u1").get(0).asText()).isEqualTo("2026-10-01");
        assertThat(records.get("UN_CONSOLIDATED/u1").get(3).asText()).isEqualTo("Oleg Sidorov");
        assertThat(records.size()).isEqualTo(4);
    }

    @Test
    void shouldLogRecordsThatAppearLeaveOrChangeEachNight() throws IOException {
        SanctionedEntity before = entity("1", ListSource.OFAC_SDN, "Ivan Petrov", "Russia");
        SanctionedEntity leaving = entity("2", ListSource.OFAC_SDN, "Acme Ltd", null);
        SanctionedEntity elsewhere = entity("u1", ListSource.UN_CONSOLIDATED, "Oleg Sidorov", "RU");
        write(
                List.of(
                        loaded(ListSource.OFAC_SDN, before, leaving),
                        loaded(ListSource.UN_CONSOLIDATED, elsewhere)),
                Instant.parse("2026-10-01T03:00:00Z"));

        JsonNode firstNight = read("changes.json").get("nights");
        assertThat(firstNight).hasSize(1);
        assertThat(firstNight.get(0).get("date").asText()).isEqualTo("2026-10-01");
        assertThat(firstNight.get(0).get("added").asInt()).isZero();
        assertThat(firstNight.get(0).get("firstLoad").get("OFAC_SDN").asInt()).isEqualTo(2);
        assertThat(firstNight.get(0).get("removed").asInt()).isZero();

        SanctionedEntity after = entity("1", ListSource.OFAC_SDN, "Ivan Petrov", "Belarus");
        SanctionedEntity added = entity("3", ListSource.OFAC_SDN, "Oleg Ivanov", "RU");
        List<FetchedSource> tonight = new ArrayList<>();
        tonight.add(loaded(ListSource.OFAC_SDN, after, added));
        tonight.add(
                new FetchedSource(
                        ListSource.UN_CONSOLIDATED,
                        FetchedSource.Status.FAILED,
                        List.of(),
                        Optional.empty(),
                        Duration.ZERO,
                        Optional.of("HTTP 503")));
        write(tonight, NOW);
        write(tonight, NOW.plusSeconds(3600));

        JsonNode nights = read("changes.json").get("nights");
        assertThat(nights).hasSize(2);
        JsonNode night = nights.get(1);
        assertThat(night.get("date").asText()).isEqualTo("2026-10-02");
        assertThat(night.get("added").asInt()).isEqualTo(1);
        assertThat(night.get("removed").asInt()).isEqualTo(1);
        assertThat(night.get("changed").asInt()).isEqualTo(1);
        assertThat(night.get("bySource").get("OFAC_SDN"))
                .extracting(JsonNode::asInt)
                .containsExactly(1, 1, 1);
        assertThat(night.get("bySource").has("UN_CONSOLIDATED")).isFalse();
        JsonNode records = night.get("records");
        assertThat(records.get("added").get(0).get("k").asText()).isEqualTo("OFAC_SDN/3");
        assertThat(records.get("added").get(0).get("n").asText()).isEqualTo("Oleg Ivanov");
        assertThat(records.get("added").get(0).get("t").asText()).isEqualTo("I");
        assertThat(records.get("added").get(0).get("c").get(0).asText()).isEqualTo("RU");
        assertThat(records.get("removed").get(0).get("k").asText()).isEqualTo("OFAC_SDN/2");
        assertThat(records.get("removed").get(0).get("n").asText()).isEqualTo("Acme Ltd");
        assertThat(records.get("changed").get(0).get("k").asText()).isEqualTo("OFAC_SDN/1");
    }

    @Test
    void shouldNotCountAListsFirstLoadOrABrieflyMissingRecordAsNewListings() throws IOException {
        List<SanctionedEntity> full = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            full.add(entity("r" + i, ListSource.OFAC_SDN, "Person " + i, "RU"));
        }
        SanctionedEntity un = entity("u1", ListSource.UN_CONSOLIDATED, "Oleg Sidorov", "RU");
        write(
                List.of(
                        loaded(ListSource.OFAC_SDN, full.toArray(SanctionedEntity[]::new)),
                        loaded(ListSource.UN_CONSOLIDATED, un)),
                Instant.parse("2026-10-01T03:00:00Z"));

        // A partial download: 200 of 300 records missing, and a list loaded for the first time
        SanctionedEntity eu = entity("e1", ListSource.EU_CONSOLIDATED, "Petr Ivanov", "RU");
        write(
                List.of(
                        loaded(
                                ListSource.OFAC_SDN,
                                full.subList(0, 100).toArray(SanctionedEntity[]::new)),
                        loaded(ListSource.UN_CONSOLIDATED, un),
                        loaded(ListSource.EU_CONSOLIDATED, eu)),
                NOW);
        JsonNode second = read("changes.json").get("nights").get(1);
        assertThat(second.get("removed").asInt()).isEqualTo(200);
        assertThat(second.get("suspect")).extracting(JsonNode::asText).containsExactly("OFAC_SDN");
        assertThat(second.get("added").asInt()).isZero();
        assertThat(second.get("firstLoad").get("EU_CONSOLIDATED").asInt()).isEqualTo(1);

        // The full list is back the next night: its records are restored, not new
        SanctionedEntity fresh = entity("r999", ListSource.OFAC_SDN, "Someone New", "IR");
        List<SanctionedEntity> back = new ArrayList<>(full);
        back.add(fresh);
        write(
                List.of(
                        loaded(ListSource.OFAC_SDN, back.toArray(SanctionedEntity[]::new)),
                        loaded(ListSource.UN_CONSOLIDATED, un),
                        loaded(ListSource.EU_CONSOLIDATED, eu)),
                NOW.plus(Duration.ofDays(1)));
        JsonNode third = read("changes.json").get("nights").get(2);
        assertThat(third.get("added").asInt()).isEqualTo(1);
        assertThat(third.get("records").get("added").get(0).get("k").asText())
                .isEqualTo("OFAC_SDN/r999");
        assertThat(third.get("restored").asInt()).isEqualTo(200);
        assertThat(third.has("suspect")).isFalse();
        JsonNode seen = read("seen.json").get("records");
        assertThat(seen.get("OFAC_SDN/r150").get(0).asText()).isEqualTo("2026-10-01");
        assertThat(seen.get("OFAC_SDN/r150").size()).isEqualTo(5);
    }

    @Test
    void shouldNotCountAFreshLastUpdatedStampAsAChange() throws IOException {
        SanctionedEntity stamped =
                entity(
                        "1",
                        ListSource.OFAC_SDN,
                        "Ivan Petrov",
                        "Russia",
                        Instant.parse("2026-10-01T03:00:10Z"));
        write(List.of(loaded(ListSource.OFAC_SDN, stamped)), Instant.parse("2026-10-01T03:00:00Z"));

        SanctionedEntity restamped =
                entity("1", ListSource.OFAC_SDN, "Ivan Petrov", "Russia", NOW.plusSeconds(10));
        write(List.of(loaded(ListSource.OFAC_SDN, restamped)), NOW);

        JsonNode record = read("entities/OFAC_SDN/0.json").get(0);
        assertThat(record.get("lastUpdated").asText()).isEqualTo("2026-10-02T03:00:10Z");
        assertThat(record.get("lastChange").asText()).isEqualTo("2026-10-01");
        JsonNode night = read("changes.json").get("nights").get(1);
        assertThat(night.get("date").asText()).isEqualTo("2026-10-02");
        assertThat(night.get("changed").asInt()).isZero();
    }

    @Test
    void shouldTreatRowsWithAnOlderDigestAsABaseline() throws IOException {
        SanctionedEntity before = entity("1", ListSource.OFAC_SDN, "Ivan Petrov", "Russia");
        write(List.of(loaded(ListSource.OFAC_SDN, before)), Instant.parse("2026-09-30T03:00:00Z"));
        // The files as an older digest wrote them: bare digests and no digest version
        ObjectNode seen = (ObjectNode) read("seen.json");
        seen.get("records")
                .forEach(row -> ((ArrayNode) row).set(2, TextNode.valueOf("0123456789abcdef")));
        mapper.writeValue(out.resolve("seen.json").toFile(), seen);
        ObjectNode changes = (ObjectNode) read("changes.json");
        changes.remove("digestVersion");
        mapper.writeValue(out.resolve("changes.json").toFile(), changes);

        SanctionedEntity after = entity("1", ListSource.OFAC_SDN, "Ivan Petrov", "Belarus");
        write(List.of(loaded(ListSource.OFAC_SDN, after)), Instant.parse("2026-10-01T03:00:00Z"));

        JsonNode record = read("entities/OFAC_SDN/0.json").get(0);
        assertThat(record.get("firstSeen").asText()).isEqualTo("2026-09-30");
        assertThat(record.get("lastChange").asText()).isEqualTo("2026-09-30");
        JsonNode nights = read("changes.json").get("nights");
        assertThat(nights).hasSize(1);
        assertThat(nights.get(0).get("date").asText()).isEqualTo("2026-10-01");
        assertThat(nights.get(0).get("changed").asInt()).isZero();

        SanctionedEntity later = entity("1", ListSource.OFAC_SDN, "Ivan Petrov", "Kazakhstan");
        write(List.of(loaded(ListSource.OFAC_SDN, later)), NOW);

        assertThat(read("entities/OFAC_SDN/0.json").get(0).get("lastChange").asText())
                .isEqualTo("2026-10-02");
        nights = read("changes.json").get("nights");
        assertThat(nights).hasSize(2);
        assertThat(nights.get(1).get("changed").asInt()).isEqualTo(1);
    }

    @Test
    void shouldPublishPhotosAndLinksWithoutMarkingTheRecordChanged() throws IOException {
        SanctionedEntity plain = entity("1", ListSource.OFAC_SDN, "Ivan Petrov", "Russia");
        write(List.of(loaded(ListSource.OFAC_SDN, plain)), Instant.parse("2026-10-01T03:00:00Z"));

        SanctionedEntity pictured =
                plain.withImages(
                                List.of(
                                        new EntityImage(
                                                "https://example.org/large.jpg",
                                                "https://example.org/thumb.jpg",
                                                "https://example.org/poster",
                                                "FBI",
                                                null)))
                        .withLinks(
                                List.of(
                                        new EntityLink(
                                                "https://example.org/poster",
                                                "Poster",
                                                LinkKind.SOURCE_PAGE,
                                                null)));
        write(List.of(loaded(ListSource.OFAC_SDN, pictured)), NOW);

        JsonNode record = read("entities/OFAC_SDN/0.json").get(0);
        assertThat(record.get("images").get(0).get("thumbnailUrl").asText())
                .isEqualTo("https://example.org/thumb.jpg");
        assertThat(record.get("links").get(0).get("kind").asText()).isEqualTo("SOURCE_PAGE");
        assertThat(record.get("lastChange").asText()).isEqualTo("2026-10-01");
    }

    @Test
    void shouldSkipListsWhenFilterExcludesThem() {
        List<FetchedSource> fetched = fetch(Set.of(ListSource.UN_CONSOLIDATED));

        assertThat(fetched)
                .filteredOn(f -> f.source() == ListSource.OFAC_SDN)
                .extracting(FetchedSource::status)
                .containsExactly(FetchedSource.Status.SKIPPED);
    }

    @Test
    void shouldReplaceTodaysHistoryRowAndKeepEarlierDaysWhenRunAgain() throws IOException {
        write(fetch(Set.of()), Instant.parse("2026-10-01T03:00:00Z"));
        write(fetch(Set.of()), NOW);
        write(fetch(Set.of()), NOW.plusSeconds(3600));

        JsonNode history = read("history.json");
        assertThat(history).hasSize(2);
        assertThat(history.get(0).get("date").asText()).isEqualTo("2026-10-01");
        assertThat(history.get(1).get("date").asText()).isEqualTo("2026-10-02");
        assertThat(history.get(1).get("bySource").get("OFAC_SDN").asInt()).isEqualTo(2);
    }

    @Test
    void shouldKeepLastCopyOfListThatFailsTonight(@TempDir Path tonight) throws IOException {
        SanctionedEntity ivan = entity("1", ListSource.OFAC_SDN, "Ivan Petrov", "Russia");
        SanctionedEntity acme = entity("2", ListSource.OFAC_SDN, "Acme Ltd", null);
        write(List.of(loaded(ListSource.OFAC_SDN, ivan, acme)), NOW);

        Instant later = NOW.plus(Duration.ofDays(1));
        List<FetchedSource> kept =
                CarryOver.from(out.toString())
                        .apply(
                                List.of(failed(ListSource.OFAC_SDN), failed(ListSource.UK_HMT)),
                                later);

        assertThat(kept.get(0).status()).isEqualTo(FetchedSource.Status.STALE);
        assertThat(kept.get(0).entities())
                .extracting(e -> e.primaryName().fullName())
                .containsExactlyInAnyOrder("Ivan Petrov", "Acme Ltd");
        assertThat(kept.get(0).entities().get(0).programs()).isNotEmpty();
        assertThat(kept.get(0).error()).contains("blocked");
        assertThat(kept.get(1).status()).isEqualTo(FetchedSource.Status.FAILED);

        new SnapshotWriter(
                        CountryNormalizer.standard(),
                        new SimilarityDeduplicator(),
                        2,
                        Clock.fixed(later, ZoneOffset.UTC))
                .write(kept, tonight, Optional.empty());
        JsonNode ofac =
                row(
                        mapper.readTree(tonight.resolve("sources.json").toFile()).get("sources"),
                        "OFAC_SDN");
        assertThat(ofac.get("status").asText()).isEqualTo("STALE");
        assertThat(ofac.get("entities").asInt()).isEqualTo(2);
        assertThat(ofac.has("staleSince")).isTrue();

        // A second failed night keeps the date it last really loaded
        List<FetchedSource> again =
                CarryOver.from(tonight.toString())
                        .apply(
                                List.of(failed(ListSource.OFAC_SDN)),
                                later.plus(Duration.ofDays(1)));
        assertThat(again.get(0).status()).isEqualTo(FetchedSource.Status.STALE);
        assertThat(again.get(0).staleSince()).isEqualTo(kept.get(0).staleSince());
    }

    @Test
    void shouldNotKeepCopyOlderThanMaxAge() throws IOException {
        write(
                List.of(
                        loaded(
                                ListSource.OFAC_SDN,
                                entity("1", ListSource.OFAC_SDN, "Ivan Petrov", "RU"))),
                NOW);

        List<FetchedSource> kept =
                CarryOver.from(out.toString())
                        .apply(
                                List.of(failed(ListSource.OFAC_SDN)),
                                NOW.plus(CarryOver.MAX_AGE).plus(Duration.ofDays(1)));

        assertThat(kept.get(0).status()).isEqualTo(FetchedSource.Status.FAILED);
    }

    @Test
    void shouldTakeListFetchedOnOtherMachineWhenItFailsTonight(@TempDir Path tonight)
            throws IOException {
        SanctionedEntity ivan = entity("1", ListSource.OFAC_SDN, "Ivan Petrov", "Russia");
        write(List.of(loaded(ListSource.OFAC_SDN, ivan)), NOW);

        Instant later = NOW.plus(Duration.ofHours(6));
        List<FetchedSource> taken =
                CarryOver.prefetched(out.toString())
                        .apply(
                                List.of(failed(ListSource.OFAC_SDN), failed(ListSource.UK_HMT)),
                                later);

        assertThat(taken.get(0).status()).isEqualTo(FetchedSource.Status.LOADED);
        assertThat(taken.get(0).entities())
                .extracting(e -> e.primaryName().fullName())
                .containsExactly("Ivan Petrov");
        assertThat(taken.get(0).error()).isEmpty();
        assertThat(taken.get(0).staleSince()).isEmpty();
        assertThat(taken.get(1).status()).isEqualTo(FetchedSource.Status.FAILED);

        new SnapshotWriter(
                        CountryNormalizer.standard(),
                        new SimilarityDeduplicator(),
                        2,
                        Clock.fixed(later, ZoneOffset.UTC))
                .write(taken, tonight, Optional.empty());
        JsonNode ofac =
                row(
                        mapper.readTree(tonight.resolve("sources.json").toFile()).get("sources"),
                        "OFAC_SDN");
        assertThat(ofac.get("status").asText()).isEqualTo("LOADED");
        assertThat(ofac.get("entities").asInt()).isEqualTo(1);
    }

    @Test
    void shouldNotTakeOtherMachinesCopyWhenOlderThanPrefetchMaxAge() throws IOException {
        write(
                List.of(
                        loaded(
                                ListSource.OFAC_SDN,
                                entity("1", ListSource.OFAC_SDN, "Ivan Petrov", "RU"))),
                NOW);

        List<FetchedSource> taken =
                CarryOver.prefetched(out.toString())
                        .apply(
                                List.of(failed(ListSource.OFAC_SDN)),
                                NOW.plus(CarryOver.PREFETCH_MAX_AGE).plus(Duration.ofHours(1)));

        assertThat(taken.get(0).status()).isEqualTo(FetchedSource.Status.FAILED);
    }

    @Test
    void shouldNotTakeOtherMachinesStaleCopyAsLoaded(@TempDir Path other) throws IOException {
        write(
                List.of(
                        loaded(
                                ListSource.OFAC_SDN,
                                entity("1", ListSource.OFAC_SDN, "Ivan Petrov", "RU"))),
                NOW);
        List<FetchedSource> stale =
                CarryOver.from(out.toString())
                        .apply(List.of(failed(ListSource.OFAC_SDN)), NOW.plusSeconds(3600));
        new SnapshotWriter(
                        CountryNormalizer.standard(),
                        new SimilarityDeduplicator(),
                        2,
                        Clock.fixed(NOW.plusSeconds(3600), ZoneOffset.UTC))
                .write(stale, other, Optional.empty());

        List<FetchedSource> taken =
                CarryOver.prefetched(other.toString())
                        .apply(List.of(failed(ListSource.OFAC_SDN)), NOW.plusSeconds(7200));

        assertThat(taken.get(0).status()).isEqualTo(FetchedSource.Status.FAILED);
    }

    private static FetchedSource failed(ListSource source) {
        return new FetchedSource(
                source,
                FetchedSource.Status.FAILED,
                List.of(),
                Optional.empty(),
                Duration.ZERO,
                Optional.of("blocked"));
    }

    private void write(List<FetchedSource> fetched, Instant at) throws IOException {
        new SnapshotWriter(
                        CountryNormalizer.standard(),
                        new SimilarityDeduplicator(),
                        2,
                        Clock.fixed(at, ZoneOffset.UTC))
                .write(fetched, out, Optional.of("abc123"));
    }

    private static List<FetchedSource> fetch(Set<ListSource> only) {
        List<ListProvider> providers =
                List.of(
                        new FakeProvider(
                                ListSource.OFAC_SDN,
                                List.of(
                                        entity("1", ListSource.OFAC_SDN, "Ivan Petrov", "Russia"),
                                        entity("2", ListSource.OFAC_SDN, "Acme Ltd", null))),
                        new FakeProvider(
                                ListSource.UN_CONSOLIDATED,
                                List.of(
                                        entity(
                                                "1",
                                                ListSource.UN_CONSOLIDATED,
                                                "Petr Ivanov",
                                                "RU"))),
                        new FakeProvider(ListSource.UK_HMT, null),
                        new FakeProvider(ListSource.UA_NSDC, List.of()),
                        new FakeProvider(ListSource.JP_MOF, List.of()));
        Set<ListSource> filter =
                only.isEmpty()
                        ? Set.of(
                                ListSource.OFAC_SDN,
                                ListSource.UN_CONSOLIDATED,
                                ListSource.UK_HMT,
                                ListSource.UA_NSDC)
                        : only;
        return new SnapshotFetcher(providers, source -> source == ListSource.UA_NSDC).fetch(filter);
    }

    private static SanctionedEntity entity(
            String id, ListSource source, String name, String nationality) {
        return entity(id, source, name, nationality, NOW);
    }

    private static SanctionedEntity entity(
            String id, ListSource source, String name, String nationality, Instant lastUpdated) {
        return new SanctionedEntity(
                id,
                EntityType.INDIVIDUAL,
                source,
                new NameInfo(name, null, null, null, null, NameType.PRIMARY, null, null),
                List.of(),
                List.of(new Address(null, "Moscow", null, null, nationality, null)),
                List.of(),
                nationality == null ? List.of() : List.of(nationality),
                List.of(),
                List.of(),
                List.of(),
                null,
                List.of(new SanctionsProgram("P1", null, source)),
                null,
                lastUpdated);
    }

    private static FetchedSource loaded(ListSource source, SanctionedEntity... entities) {
        return new FetchedSource(
                source,
                FetchedSource.Status.LOADED,
                List.of(entities),
                Optional.empty(),
                Duration.ZERO,
                Optional.empty());
    }

    @Test
    void shouldWriteDownloadsOfOpenListsOnlyWhenSnapshotIsWritten() throws IOException {
        write(fetch(Set.of()), NOW);

        List<String> csv = Files.readAllLines(out.resolve("downloads/targets.csv"));
        assertThat(csv.get(0)).startsWith("key,source,id,type,name,aliases,");
        assertThat(csv).hasSize(3);
        assertThat(csv.get(1)).startsWith("OFAC_SDN/1,OFAC_SDN,1,individual,Ivan Petrov,");
        assertThat(String.join("\n", csv)).doesNotContain("UN_CONSOLIDATED");

        List<String> jsonl;
        try (var in =
                new java.util.zip.GZIPInputStream(
                        Files.newInputStream(out.resolve("downloads/targets.jsonl.gz")))) {
            jsonl =
                    new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
                            .lines()
                            .toList();
        }
        assertThat(jsonl).hasSize(2);
        JsonNode first = mapper.readTree(jsonl.get(0));
        assertThat(first.get("key").asText()).isEqualTo("OFAC_SDN/1");
        assertThat(first.get("primaryName").get("fullName").asText()).isEqualTo("Ivan Petrov");
        assertThat(first.get("firstSeen").asText()).isEqualTo("2026-10-02");

        List<JsonNode> objects = new ArrayList<>();
        try (var in =
                new java.util.zip.GZIPInputStream(
                        Files.newInputStream(out.resolve("downloads/entities.jsonl.gz")))) {
            for (String l :
                    new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
                            .lines()
                            .toList()) {
                objects.add(mapper.readTree(l));
            }
        }
        assertThat(objects)
                .filteredOn(o -> o.get("schema").asText().equals("Person"))
                .hasSize(2)
                .first()
                .satisfies(
                        o ->
                                assertThat(o.get("properties").get("name").get(0).asText())
                                        .isEqualTo("Ivan Petrov"));
        assertThat(objects).extracting(o -> o.get("schema").asText()).contains("Sanction");
        assertThat(objects.toString()).doesNotContain("UN_CONSOLIDATED");

        JsonNode index = read("downloads/index.json");
        assertThat(index.get("records").asInt()).isEqualTo(2);
        assertThat(index.get("files"))
                .extracting(f -> f.get("path").asText())
                .containsExactly(
                        "targets.csv",
                        "targets.jsonl.gz",
                        "entities.jsonl.gz",
                        "changes.csv",
                        "changes.jsonl");
        assertThat(index.get("files").get(0).get("sha256").asText()).hasSize(64);
        JsonNode ofac = row(index.get("sources"), "OFAC_SDN");
        assertThat(ofac.get("included").asBoolean()).isTrue();
        assertThat(ofac.get("records").asInt()).isEqualTo(2);
        assertThat(ofac.get("attribution").asText()).contains("Office of Foreign Assets Control");
        JsonNode un = row(index.get("sources"), "UN_CONSOLIDATED");
        assertThat(un.get("included").asBoolean()).isFalse();
        assertThat(un.get("status").asText()).isEqualTo("UNCLEAR");
        assertThat(un.get("records").asInt()).isZero();

        assertThat(
                        row(read("sources.json").get("sources"), "UK_HMT")
                                .get("reuse")
                                .get("licence")
                                .asText())
                .isEqualTo("Open Government Licence v3.0");
    }

    @Test
    void shouldWriteTonightsChangesOfOpenListsWhenRecordsAppearAndLeave() throws IOException {
        write(fetch(Set.of()), NOW);
        write(
                List.of(
                        loaded(
                                ListSource.OFAC_SDN,
                                entity("1", ListSource.OFAC_SDN, "Ivan Petrov", "Russia"),
                                entity("3", ListSource.OFAC_SDN, "New Name, Jr.", null)),
                        loaded(ListSource.UN_CONSOLIDATED)),
                NOW.plus(Duration.ofDays(1)));

        List<String> changes = Files.readAllLines(out.resolve("downloads/changes.csv"));
        assertThat(changes)
                .containsExactly(
                        "date,change,key,source,name,type,countries,programs",
                        "2026-10-03,added,OFAC_SDN/3,OFAC_SDN,\"New Name, Jr.\",individual,,P1",
                        "2026-10-03,removed,OFAC_SDN/2,OFAC_SDN,Acme Ltd,individual,,");
        assertThat(Files.readAllLines(out.resolve("downloads/changes.jsonl"))).hasSize(2);
    }

    @Test
    void shouldQuoteCsvFieldWhenItHoldsCommaQuoteOrLineBreak() {
        assertThat(Downloads.field("plain")).isEqualTo("plain");
        assertThat(Downloads.field("a, b")).isEqualTo("\"a, b\"");
        assertThat(Downloads.field("say \"hi\"")).isEqualTo("\"say \"\"hi\"\"\"");
        assertThat(Downloads.field("line one\r\n  line two")).isEqualTo("line one line two");
        assertThat(Downloads.field(null)).isEmpty();
    }

    private JsonNode read(String file) throws IOException {
        return mapper.readTree(out.resolve(file).toFile());
    }

    private static JsonNode entry(JsonNode entries, String key) {
        for (JsonNode entry : entries) {
            if (key.equals(entry.get("k").asText())) {
                return entry;
            }
        }
        throw new AssertionError("No entry for " + key);
    }

    private static JsonNode row(JsonNode sources, String source) {
        for (JsonNode row : sources) {
            if (source.equals(row.get("source").asText())) {
                return row;
            }
        }
        throw new AssertionError("No row for " + source);
    }

    private static String status(JsonNode sources, String source) {
        return row(sources, source).get("status").asText();
    }

    private record FakeProvider(ListSource source, List<SanctionedEntity> entities)
            implements ListProvider {

        @Override
        public ListMetadata metadata() {
            return new ListMetadata(
                    source, NOW, null, "hash", URI.create("https://example.test/" + source), 0);
        }

        @Override
        public List<SanctionedEntity> fetch() throws ListIngestionException {
            if (entities == null) {
                throw new ListIngestionException("HTTP 403", source);
            }
            return entities;
        }

        @Override
        public boolean hasUpdates(ListMetadata previousMetadata) {
            return true;
        }
    }
}
