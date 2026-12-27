package ledger.query.search;

import java.time.Instant;
import java.util.regex.Pattern;

/** Validated account search parameters. Each invalid input names exactly one parameter. */
record SearchRequest(String accountId, String type, String currency, Instant occurredFrom, Instant occurredTo,
        int limit, Cursor after) {

    private static final Pattern CURRENCY = Pattern.compile("[A-Z]{3}");
    // Same grammar as the journal's posting types, which are an open set: an unknown one just matches nothing.
    private static final Pattern TYPE = Pattern.compile("[A-Z][A-Z0-9_]{2,63}");

    static SearchRequest of(String accountId, String type, String currency, String occurredFrom, String occurredTo,
            String limit, String cursor) {
        Parameters.accountId(accountId);
        if (type != null && !TYPE.matcher(type).matches()) {
            throw new InvalidParameterException("type",
                    "type must be 3 to 64 upper-case letters, digits or underscores, starting with a letter");
        }
        if (currency != null && !CURRENCY.matcher(currency).matches()) {
            throw new InvalidParameterException("currency", "currency must be an ISO 4217 alphabetic code");
        }
        Parameters.Period period = Parameters.period(occurredFrom, occurredTo);
        return new SearchRequest(accountId, type, currency, period.from(), period.to(), Parameters.limit(limit),
                Parameters.cursor(cursor));
    }
}
