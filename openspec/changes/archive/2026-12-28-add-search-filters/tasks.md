# Tasks

## 1. Projection

- [x] 1.1 Add two Liquibase changesets with rollback, listed last in `query`'s master changelog: a partial index on `query.transaction (reference_id, occurred_at DESC, id DESC)` where `reference_id` is not null; and a nullable `type text` on `query.account_transaction`, filled from `query.transaction` for the postings held, with an index on `(account_id, type, occurred_at DESC, transaction_id DESC)`. Extend `query`'s schema test with the column and both indexes and verify it passes
- [x] 1.2 Write the type to the account index during ingestion; verify with ingestion tests that every account row of a posting has its type, and that a posting without a type gives null
- [x] 1.3 Extend the migration tests: store postings, typed and untyped, and their account index rows with the changelog as it was before 1.1, run the rest, and verify the account index rows equal those ingestion writes for the same postings
- [x] 1.4 Update `services/query/docs/data-model.md` from the implemented code; verify it matches the schema test

## 2. Type filter

- [x] 2.1 Extend `services/query/query-app/src/main/openapi/openapi.yaml` first: `type` on `GET /accounts/{accountId}/transactions`, with the journal's pattern, and `type` in the problem's `parameter` values; verify the OpenAPI document test passes
- [x] 2.2 Implement the filter; cover every scenario of "Type filter" and "Malformed type" with web tests checked against the document, including paging with a type; verify the existing search tests pass unchanged

## 3. Search by reference

- [x] 3.1 Extend the OpenAPI document first: `GET /transactions` with required `referenceId` (1 to 128 characters), `limit` and `cursor`, the existing page and problem responses, an example with a clearing and its authorization, and `referenceId` in the problem's `parameter` values; verify the OpenAPI document test passes
- [x] 3.2 Implement the search, sharing items, order, paging and the `limit` and `cursor` checks with account search; cover every scenario of "Search transactions by reference" and "Missing or unusable reference" with web tests checked against the document, plus a reference containing U+0000; verify `cd services/query && ./gradlew test` passes
- [x] 3.3 Update `services/query/docs/transaction-search.md` from the implemented code and add an example request to `README.md`; verify the links resolve. The request itself is checked in 4.2

## 4. Integration

- [x] 4.1 Run `./gradlew build` at the repo root and verify it passes
- [x] 4.2 Upgrade check with existing data, using a separate Compose project name, other ports and no existing volumes: start the stack from `main` and record the journal's `topUp`, `cardAuthorization`, `cardClearing` and `cardRefund` examples; rebuild `query-app` from this change, then record `cardPartialClearing`. Verify through the gateway that `referenceId=card-7f3a9c` returns the refund, both clearings and the authorization, in that order, without the top-up; that `int_INTERCHANGE_INCOME` with `type=CARD_REFUND` returns only the refund and with `type=CARD_CLEARING` both clearings; and that the `README.md` request works as written apart from the port
- [x] 4.3 In that stack, insert 200,000 generated clearings and 20 refunds on one internal account directly into `query`'s database, each payment with its own reference; read the refunds by `type` and one payment by `referenceId`, and record both response times and query plans in the pull request; verify each plan uses its new index and reads only matching rows. Then remove only that project's containers and volumes
- [x] 4.4 Final docs check: verify the docs listed in the proposal match the implemented code, the `docs/README.md` index is still right, and the container diagram is still accurate

## Workflow follow-up

- Archive the change after review. The main spec's Purpose names only search by account: extend it to search by reference when syncing.
