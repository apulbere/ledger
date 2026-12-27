package ledger.query.search;

/** Validated parameters of the search by reference. Each invalid input names exactly one parameter. */
record ReferenceRequest(String referenceId, int limit, Cursor after) {

    // The journal's limit, counted the same way.
    private static final int MAX_REFERENCE_ID_LENGTH = 128;

    static ReferenceRequest of(String referenceId, String limit, String cursor) {
        if (referenceId == null || referenceId.isEmpty()) {
            throw new InvalidParameterException("referenceId", "referenceId is required");
        }
        if (referenceId.length() > MAX_REFERENCE_ID_LENGTH) {
            throw new InvalidParameterException("referenceId",
                    "referenceId is longer than " + MAX_REFERENCE_ID_LENGTH + " characters");
        }
        // Postgres text cannot hold it, so no posting has it and binding it would fail.
        if (referenceId.indexOf('\0') >= 0) {
            throw new InvalidParameterException("referenceId", "referenceId must not contain U+0000");
        }
        return new ReferenceRequest(referenceId, Parameters.limit(limit), Parameters.cursor(cursor));
    }
}
