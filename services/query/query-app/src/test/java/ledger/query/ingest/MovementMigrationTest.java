package ledger.query.ingest;

import static ledger.query.Fixtures.credit;
import static ledger.query.Fixtures.debit;
import static ledger.query.Fixtures.held;
import static ledger.query.Fixtures.posting;
import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import ledger.journal.events.TransactionPosted;
import ledger.query.Fixtures;
import liquibase.Scope;
import liquibase.command.CommandScope;
import liquibase.command.core.UpdateCommandStep;
import liquibase.command.core.UpdateCountCommandStep;
import liquibase.command.core.helpers.DbUrlConnectionArgumentsCommandStep;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

/** Postings held before account movements existed get the same movements as if ingested after. */
@Testcontainers
class MovementMigrationTest {

    private static final String CHANGELOG = "db/changelog/db.changelog-master.yaml";

    /** Changesets before the movements: schema, transaction, account index, balance version, posting type. */
    private static final int BEFORE_MOVEMENTS = 5;

    private static final Instant T = Instant.parse("2026-11-21T10:00:00Z");

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18");

    @Test
    void backfillEqualsIngestion() throws Exception {
        List<TransactionPosted> postings = postings();

        List<String> backfilled = inFreshDatabase((url, jdbc) -> {
            migrate(url, BEFORE_MOVEMENTS);
            postings.forEach(p -> insertPosting(jdbc, p));
            migrate(url, null);
            return movements(jdbc);
        });
        List<String> ingested = inFreshDatabase((url, jdbc) -> {
            migrate(url, null);
            PostingStore store = new PostingStore(jdbc, JsonMapper.builder().build());
            postings.forEach(store::store);
            return movements(jdbc);
        });

        // Clearing 3 accounts, refund 3, FX 3 accounts with the customer in 2 currencies, internal 2, repeated 2.
        assertThat(backfilled).hasSize(14).isEqualTo(ingested);
    }

    private static List<TransactionPosted> postings() {
        String customer = Fixtures.customer();
        return List.of(
                posting("CARD_CLEARING", T, List.of(held(debit(customer, 5730, "EUR")),
                        credit("int_SETTLEMENT_VISA", 4990, "EUR"), credit("int_INTERCHANGE_INCOME", 10, "EUR"),
                        credit(customer, 730, "EUR"))),
                posting("CARD_REFUND", T.plusSeconds(60), List.of(credit(customer, 5000, "EUR"),
                        debit("int_SETTLEMENT_VISA", 4990, "EUR"), debit("int_INTERCHANGE_INCOME", 10, "EUR"))),
                posting("FX_CONVERSION", T, List.of(
                        debit(customer, 10000, "EUR"), credit("int_FX_POSITION_EUR", 10000, "EUR"),
                        debit("int_FX_POSITION_USD", 11000, "USD"), credit(customer, 11000, "USD"))),
                posting("SCHEME_SETTLEMENT", T, List.of(
                        debit("int_SETTLEMENT_VISA", 100, "EUR"), credit("int_BANK_NOSTRO_EUR", 100, "EUR"))),
                posting("TEST_POSTING", T, List.of(
                        credit("int_FEES_EUR", 100, "EUR"), debit("int_FEES_EUR", 30, "EUR"),
                        credit("int_FEES_EUR", 5, "EUR"), debit("int_BANK_NOSTRO_EUR", 75, "EUR"))));
    }

    /** The row the previous version stored. */
    private static void insertPosting(JdbcClient jdbc, TransactionPosted p) {
        jdbc.sql("""
                INSERT INTO query.transaction (id, occurred_at, posted_at, entries, versions, type)
                VALUES (?::uuid, ?::timestamptz, ?::timestamptz, ?::jsonb, ?::jsonb, ?)
                """).params(p.getId(), p.getOccurredAt(), p.getPostedAt(), p.getEntries(), p.getVersions(), p.getType())
                .update();
    }

    private static List<String> movements(JdbcClient jdbc) {
        return jdbc.sql("SELECT m::text FROM query.account_movement m ORDER BY 1").query(String.class).list();
    }

    private interface Work {
        List<String> run(String url, JdbcClient jdbc) throws Exception;
    }

    private static List<String> inFreshDatabase(Work work) throws Exception {
        String name = "migration_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection admin = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             Statement statement = admin.createStatement()) {
            statement.execute("CREATE DATABASE " + name);
        }
        String url = POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/" + name);
        SingleConnectionDataSource ds =
                new SingleConnectionDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword(), true);
        try {
            return work.run(url, JdbcClient.create(ds));
        } finally {
            ds.destroy();
        }
    }

    /** Runs the changelog up to {@code count} changesets, or all of it when {@code count} is null. */
    private static void migrate(String url, Integer count) throws Exception {
        Scope.child(Map.of(Scope.Attr.resourceAccessor.name(), new ClassLoaderResourceAccessor()), () -> {
            CommandScope update = count == null
                    ? new CommandScope(UpdateCommandStep.COMMAND_NAME)
                            .addArgumentValue(UpdateCommandStep.CHANGELOG_FILE_ARG, CHANGELOG)
                    : new CommandScope(UpdateCountCommandStep.COMMAND_NAME)
                            .addArgumentValue(UpdateCountCommandStep.CHANGELOG_FILE_ARG, CHANGELOG)
                            .addArgumentValue(UpdateCountCommandStep.COUNT_ARG, count);
            update.addArgumentValue(DbUrlConnectionArgumentsCommandStep.URL_ARG, url)
                    .addArgumentValue(DbUrlConnectionArgumentsCommandStep.USERNAME_ARG, POSTGRES.getUsername())
                    .addArgumentValue(DbUrlConnectionArgumentsCommandStep.PASSWORD_ARG, POSTGRES.getPassword())
                    .execute();
        });
    }
}
