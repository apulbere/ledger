package ledger.query.search;

import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Sums posting entries on request, per currency and posting type. */
@Component
class AccountTotals {

    record Item(String currency, String type, long postingCount, long debits, long credits) {
    }

    record Totals(List<Item> items) {
    }

    private final JdbcClient jdbc;

    AccountTotals(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Totals totals(TotalsRequest request) {
        // sum() is numeric; the cast fails on a total beyond 64 bits instead of returning a wrong one.
        // A posting can have several of the selected entries: count it once.
        // Types are ordered by code point, whatever the database's collation.
        StringBuilder sql = new StringBuilder("""
                SELECT currency, type, count(DISTINCT transaction_id) AS posting_count,
                       coalesce(sum(amount) FILTER (WHERE direction = 'DEBIT'), 0)::bigint AS debits,
                       coalesce(sum(amount) FILTER (WHERE direction = 'CREDIT'), 0)::bigint AS credits
                FROM query.transaction_entry
                WHERE\s""");
        sql.append(request.accountId() != null ? "account_id = :selected" : "account_type = :selected");
        if (request.period().from() != null) {
            sql.append(" AND occurred_at >= :occurredFrom");
        }
        if (request.period().to() != null) {
            sql.append(" AND occurred_at < :occurredTo");
        }
        sql.append(" GROUP BY currency, type ORDER BY currency, type COLLATE \"C\"");

        JdbcClient.StatementSpec statement = jdbc.sql(sql.toString())
                .param("selected", request.accountId() != null ? request.accountId() : request.accountType().name());
        if (request.period().from() != null) {
            statement = statement.param("occurredFrom", request.period().from().atOffset(ZoneOffset.UTC));
        }
        if (request.period().to() != null) {
            statement = statement.param("occurredTo", request.period().to().atOffset(ZoneOffset.UTC));
        }
        return new Totals(statement.query((rs, i) -> new Item(
                rs.getString("currency"),
                rs.getString("type"),
                rs.getLong("posting_count"),
                rs.getLong("debits"),
                rs.getLong("credits"))).list());
    }
}
