package dev.sieve.store.revision;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.ingest.dataset.DatasetVersion;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Keeps every content each record has had, tagged with the dataset versions it was valid in, so the
 * records of any past version can be rebuilt (roadmap 4.2).
 */
public class EntityRevisionStore {

    private static final Logger log = LoggerFactory.getLogger(EntityRevisionStore.class);
    private static final int BATCH_SIZE = 1000;
    private static final int FETCH_SIZE = 2000;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final ObjectMapper objectMapper;

    /**
     * Creates the store.
     *
     * @param jdbc access to the database
     * @param transactions runs each version's changes in one transaction
     * @param objectMapper writes and reads the {@code data} column, as the entity store does
     */
    public EntityRevisionStore(
            JdbcTemplate jdbc, TransactionTemplate transactions, ObjectMapper objectMapper) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.transactions = Objects.requireNonNull(transactions, "transactions must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    /**
     * The earliest dataset version whose records are kept.
     *
     * @return the version, empty while nothing is stored
     */
    public Optional<Long> earliestVersion() {
        return Optional.ofNullable(
                jdbc.queryForObject("SELECT MIN(from_version) FROM entity_revision", Long.class));
    }

    /**
     * Stores the given records as the content of {@code version} when no revisions are stored yet,
     * so a server that already holds data starts keeping history from now on.
     *
     * @param entities the records currently loaded
     * @param version the dataset version they make up
     * @return the number of records stored, 0 when revisions already existed
     */
    public int seedIfEmpty(Collection<SanctionedEntity> entities, long version) {
        Integer stored =
                transactions.execute(
                        status -> {
                            Boolean any =
                                    jdbc.queryForObject(
                                            "SELECT EXISTS (SELECT 1 FROM entity_revision)",
                                            Boolean.class);
                            if (Boolean.TRUE.equals(any)) {
                                return 0;
                            }
                            insert(new ArrayList<>(entities), version);
                            return entities.size();
                        });
        int n = stored == null ? 0 : stored;
        if (n > 0) {
            log.info("Record revisions seeded [records={}, version={}]", n, version);
        }
        return n;
    }

    /**
     * Stores what a new dataset version changed: records it added or changed get a new revision
     * from this version, and the revisions they replace or that were removed end at it.
     *
     * @param version the new version
     * @param index the index holding the version's records
     */
    public void record(DatasetVersion version, EntityIndex index) {
        long n = version.number();
        Set<String> ended = new LinkedHashSet<>();
        List<SanctionedEntity> fresh = new ArrayList<>();
        for (Map.Entry<?, DatasetVersion.SourceChange> e : version.sources().entrySet()) {
            DatasetVersion.SourceChange change = e.getValue();
            ended.addAll(change.changed());
            ended.addAll(change.removed());
            for (String id : change.added()) {
                index.findById(id).ifPresent(fresh::add);
            }
            for (String id : change.changed()) {
                index.findById(id).ifPresent(fresh::add);
            }
        }
        // An added id may still have an open revision if it was removed and came back in between.
        fresh.forEach(entity -> ended.add(entity.id()));
        transactions.executeWithoutResult(
                status -> {
                    List<String> ids = new ArrayList<>(ended);
                    for (int i = 0; i < ids.size(); i += BATCH_SIZE) {
                        List<String> batch = ids.subList(i, Math.min(ids.size(), i + BATCH_SIZE));
                        jdbc.batchUpdate(
                                "UPDATE entity_revision SET to_version = ? WHERE entity_id = ? AND"
                                        + " to_version IS NULL",
                                batch,
                                batch.size(),
                                (ps, id) -> {
                                    ps.setLong(1, n);
                                    ps.setString(2, id);
                                });
                    }
                    insert(fresh, n);
                });
        log.info(
                "Record revisions stored [version={}, new={}, ended={}]",
                n,
                fresh.size(),
                ended.size());
    }

    /**
     * Stores a new dataset version: its changes when history is already kept, otherwise every
     * record of it as the start of history. For a server that loads all lists at every start (the
     * Vert.x server), so the first version it records is complete.
     *
     * @param version the new version
     * @param index the index holding the version's records
     */
    public void recordOrSeed(DatasetVersion version, EntityIndex index) {
        if (seedIfEmpty(index.all(), version.number()) == 0) {
            record(version, index);
        }
    }

    /**
     * Hands every record of a past dataset version to the consumer.
     *
     * @param version the version
     * @param consumer receives each record
     * @return the number of records
     */
    public int forEachAt(long version, Consumer<SanctionedEntity> consumer) {
        int[] count = {0};
        transactions.executeWithoutResult(
                status -> {
                    jdbc.setFetchSize(FETCH_SIZE);
                    jdbc.query(
                            "SELECT entity_id, data FROM entity_revision WHERE from_version <= ?"
                                    + " AND (to_version IS NULL OR to_version > ?)",
                            (RowCallbackHandler)
                                    rs -> {
                                        consumer.accept(read(rs.getString(1), rs.getString(2)));
                                        count[0]++;
                                    },
                            version,
                            version);
                });
        return count[0];
    }

    private void insert(List<SanctionedEntity> entities, long version) {
        for (int i = 0; i < entities.size(); i += BATCH_SIZE) {
            List<SanctionedEntity> batch =
                    entities.subList(i, Math.min(entities.size(), i + BATCH_SIZE));
            jdbc.batchUpdate(
                    "INSERT INTO entity_revision (entity_id, list_source, from_version, data)"
                            + " VALUES (?, ?, ?, CAST(? AS JSONB))",
                    batch,
                    batch.size(),
                    (ps, e) -> {
                        ps.setString(1, e.id());
                        ps.setString(2, e.listSource().name());
                        ps.setLong(3, version);
                        ps.setString(4, write(e));
                    });
        }
    }

    private String write(SanctionedEntity entity) {
        try {
            return objectMapper.writeValueAsString(entity);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize entity " + entity.id(), e);
        }
    }

    private SanctionedEntity read(String id, String json) {
        try {
            return objectMapper.readValue(json, SanctionedEntity.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to read stored revision " + id, e);
        }
    }
}
