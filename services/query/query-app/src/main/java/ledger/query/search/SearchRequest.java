package ledger.query.search;

import java.time.Instant;
import java.util.regex.Pattern;

/** Validated search parameters. Each invalid input names exactly one parameter. */
record SearchRequest(String accountId, String currency, Instant occurredFrom, Instant occurredTo, int limit,
        Cursor after) {

    static final int DEFAULT_LIMIT = 20;
    static final int MAX_LIMIT = 100;

    private static final Pattern CURRENCY = Pattern.compile("[A-Z]{3}");

    static SearchRequest of(String accountId, String currency, String occurredFrom, String occurredTo,
            String limit, String cursor) {
        Parameters.accountId(accountId);
        if (currency != null && !CURRENCY.matcher(currency).matches()) {
            throw new InvalidParameterException("currency", "currency must be an ISO 4217 alphabetic code");
        }
        Parameters.Period period = Parameters.period(occurredFrom, occurredTo);
        return new SearchRequest(accountId, currency, period.from(), period.to(), limit(limit),
                cursor == null ? null : Cursor.decode(cursor));
    }

    private static int limit(String value) {
        if (value == null) {
            return DEFAULT_LIMIT;
        }
        try {
            int limit = Integer.parseInt(value);
            if (limit >= 1 && limit <= MAX_LIMIT) {
                return limit;
            }
        } catch (NumberFormatException e) {
            // reported below
        }
        throw new InvalidParameterException("limit", "limit must be an integer from 1 to " + MAX_LIMIT);
    }
}
