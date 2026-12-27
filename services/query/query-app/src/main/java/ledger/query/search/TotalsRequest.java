package ledger.query.search;

/** Validated totals parameters: exactly one of {@code accountId} and {@code accountType} is set. */
record TotalsRequest(String accountId, AccountType accountType, Parameters.Period period) {

    enum AccountType {
        CUSTOMER,
        INTERNAL
    }

    static TotalsRequest of(String accountId, String accountType, String occurredFrom, String occurredTo) {
        if (accountId == null && accountType == null) {
            throw new InvalidParameterException("accountId", "One of accountId and accountType is required");
        }
        if (accountId != null && accountType != null) {
            throw new InvalidParameterException("accountType", "accountType cannot be combined with accountId");
        }
        return new TotalsRequest(
                accountId == null ? null : Parameters.accountId(accountId),
                accountType == null ? null : accountType(accountType),
                Parameters.period(occurredFrom, occurredTo));
    }

    private static AccountType accountType(String value) {
        try {
            return AccountType.valueOf(value);
        } catch (IllegalArgumentException e) {
            throw new InvalidParameterException("accountType", "accountType must be CUSTOMER or INTERNAL");
        }
    }
}
