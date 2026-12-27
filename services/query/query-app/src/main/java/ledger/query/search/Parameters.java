package ledger.query.search;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;

/** Checks shared by the read endpoints. Each invalid input names exactly one parameter. */
final class Parameters {

    // Same grammar as the journal's account ids.
    private static final Pattern ACCOUNT_ID =
            Pattern.compile("cus_[0-7][0-9a-hjkmnp-tv-z]{25}|int_[A-Z][A-Z0-9_]{2,63}");

    /** Occurrence time range: {@code from} inclusive, {@code to} exclusive, null when unbounded. */
    record Period(Instant from, Instant to) {
    }

    private Parameters() {
    }

    static String accountId(String value) {
        if (!ACCOUNT_ID.matcher(value).matches()) {
            throw new InvalidParameterException("accountId", "accountId must be a cus_ or int_ account id");
        }
        return value;
    }

    static Period period(String occurredFrom, String occurredTo) {
        Instant from = timestamp("occurredFrom", occurredFrom);
        Instant to = timestamp("occurredTo", occurredTo);
        if (from != null && to != null && !from.isBefore(to)) {
            throw new InvalidParameterException("occurredTo", "occurredTo must be after occurredFrom");
        }
        return new Period(from, to);
    }

    private static Instant timestamp(String name, String value) {
        if (value == null) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (DateTimeParseException e) {
            throw new InvalidParameterException(name, name + " must be an RFC 3339 timestamp");
        }
    }
}
