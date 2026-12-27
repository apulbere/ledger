package ledger.query.search;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Keyset-paged search by account or by reference, newest occurrence first. */
@Component
class TransactionSearch {

    record Posting(String id, String type, String referenceId, String occurredAt, String postedAt,
            String description, JsonNode metadata, JsonNode entries, JsonNode versions) {
    }

    record Page(List<Posting> items, String nextCursor) {
    }

    private record Row(Posting posting, Cursor position) {
    }

    private final JdbcClient jdbc;
    private final JsonMapper json;

    TransactionSearch(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    Page search(SearchRequest request) {
        StringBuilder sql = new StringBuilder("""
                FROM query.account_transaction a
                JOIN query.transaction t ON t.id = a.transaction_id
                WHERE a.account_id = :accountId
                """);
        Map<String, Object> params = new HashMap<>();
        params.put("accountId", request.accountId());
        if (request.type() != null) {
            sql.append(" AND a.type = :type");
            params.put("type", request.type());
        }
        if (request.currency() != null) {
            sql.append(" AND a.currencies @> ARRAY[CAST(:currency AS char(3))]");
            params.put("currency", request.currency());
        }
        if (request.occurredFrom() != null) {
            sql.append(" AND a.occurred_at >= :occurredFrom");
            params.put("occurredFrom", request.occurredFrom().atOffset(ZoneOffset.UTC));
        }
        if (request.occurredTo() != null) {
            sql.append(" AND a.occurred_at < :occurredTo");
            params.put("occurredTo", request.occurredTo().atOffset(ZoneOffset.UTC));
        }
        return page(sql, params, "a.occurred_at", "a.transaction_id", request.limit(), request.after());
    }

    Page search(ReferenceRequest request) {
        StringBuilder sql = new StringBuilder("""
                FROM query.transaction t
                WHERE t.reference_id = :referenceId
                """);
        Map<String, Object> params = new HashMap<>();
        params.put("referenceId", request.referenceId());
        return page(sql, params, "t.occurred_at", "t.id", request.limit(), request.after());
    }

    /** One page of the selected postings; the order columns are those of the index the selection uses. */
    private Page page(StringBuilder selection, Map<String, Object> params, String occurredAtColumn, String idColumn,
            int limit, Cursor after) {
        String order = occurredAtColumn + " DESC, " + idColumn + " DESC";
        if (after != null) {
            selection.append(" AND (" + occurredAtColumn + ", " + idColumn + ") < (:afterOccurredAt, :afterId)");
            params.put("afterOccurredAt", after.occurredAt().atOffset(ZoneOffset.UTC));
            params.put("afterId", after.id());
        }
        params.put("fetch", limit + 1);
        JdbcClient.StatementSpec statement = jdbc.sql("""
                SELECT t.id, t.type, t.reference_id, t.occurred_at, t.posted_at, t.description,
                       t.metadata::text AS metadata, t.entries::text AS entries, t.versions::text AS versions
                """ + selection + " ORDER BY " + order + " LIMIT :fetch").params(params);

        List<Row> rows = statement.query((rs, i) -> {
            Instant occurredAt = rs.getObject("occurred_at", java.time.OffsetDateTime.class).toInstant();
            UUID id = rs.getObject("id", UUID.class);
            String metadata = rs.getString("metadata");
            return new Row(new Posting(
                    id.toString(),
                    rs.getString("type"),
                    rs.getString("reference_id"),
                    occurredAt.toString(),
                    rs.getObject("posted_at", java.time.OffsetDateTime.class).toInstant().toString(),
                    rs.getString("description"),
                    metadata == null ? null : json.readTree(metadata),
                    json.readTree(rs.getString("entries")),
                    json.readTree(rs.getString("versions"))),
                    new Cursor(occurredAt, id));
        }).list();

        boolean more = rows.size() > limit;
        List<Row> page = more ? rows.subList(0, limit) : rows;
        return new Page(page.stream().map(Row::posting).toList(),
                more ? page.getLast().position().encode() : null);
    }
}
