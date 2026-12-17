package dev.sieve.store;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.util.Objects;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A PostgreSQL connection pool with Sieve's schema migrated, for a server that is not a Spring Boot
 * application (the Vert.x server). The Spring server gets the same pool and migrations from Spring
 * Boot.
 */
public final class StoreDatabase implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(StoreDatabase.class);

    private final HikariDataSource dataSource;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    private StoreDatabase(HikariDataSource dataSource) {
        this.dataSource = dataSource;
        this.jdbc = new JdbcTemplate(dataSource);
        this.transactions = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
    }

    /**
     * Connects and migrates the schema to the latest version.
     *
     * @param url JDBC URL, for example {@code jdbc:postgresql://localhost:5432/sieve}
     * @param user database user, or {@code null}
     * @param password database password, or {@code null}
     * @return the open database
     */
    public static StoreDatabase connect(String url, String user, String password) {
        Objects.requireNonNull(url, "url must not be null");
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(url);
        if (user != null && !user.isBlank()) {
            config.setUsername(user);
        }
        if (password != null) {
            config.setPassword(password);
        }
        config.setMaximumPoolSize(10);
        config.setPoolName("sieve-store");
        HikariDataSource dataSource = new HikariDataSource(config);
        try {
            migrate(dataSource);
        } catch (RuntimeException e) {
            dataSource.close();
            throw e;
        }
        log.info("Database ready [url={}]", redact(url));
        return new StoreDatabase(dataSource);
    }

    /**
     * Applies Sieve's Flyway migrations ({@code classpath:db/migration}).
     *
     * @param dataSource the database
     */
    public static void migrate(DataSource dataSource) {
        Flyway.configure().dataSource(dataSource).load().migrate();
    }

    /**
     * The connection pool.
     *
     * @return the data source
     */
    public DataSource dataSource() {
        return dataSource;
    }

    /**
     * JDBC helper over the pool.
     *
     * @return the template
     */
    public JdbcTemplate jdbc() {
        return jdbc;
    }

    /**
     * Runs work in one transaction.
     *
     * @return the template
     */
    public TransactionTemplate transactions() {
        return transactions;
    }

    @Override
    public void close() {
        dataSource.close();
    }

    private static String redact(String url) {
        int query = url.indexOf('?');
        return query < 0 ? url : url.substring(0, query);
    }
}
