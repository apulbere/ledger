# Tasks

## 1. Projection

- [x] 1.1 Add a Liquibase changeset with rollback, listed last in `query`'s master changelog, that creates `query.account_movement` as in the design ER diagram (primary key `(account_id, transaction_id, currency)`, foreign key to `query.transaction`, indexes on `(account_id, occurred_at)` and `(account_type, occurred_at)`) and fills it from the `entries` of every posting held; extend `query`'s schema test with the columns, keys and indexes and verify it passes
- [x] 1.2 Write the rows during ingestion, in the posting's transaction and only when the posting was inserted, derived in SQL from the stored `entries`; verify with ingestion tests: a clearing with interchange gives one row each for the customer, settlement and interchange, a partial clearing keeps the customer's 5730 debit and 730 credit apart in one row, a hold gives one customer row with equal debit and credit, an FX posting gives the customer one row per currency, and a redelivered posting adds none
- [x] 1.3 Add a migration test that stores postings (partial clearing, refund, FX, internal only, several entries on one account) with the changelog as it was before 1.1, runs the rest, and compares the rows with those ingestion writes for the same postings; verify they are equal
- [x] 1.4 Update `services/query/docs/data-model.md` and `services/query/docs/ingestion.md` from the implemented code; verify the table matches the schema test

## 2. Totals endpoint

- [x] 2.1 Extend `services/query/query-app/src/main/openapi/openapi.yaml` first: `GET /totals` with `accountId`, `accountType`, `occurredFrom` and `occurredTo`, the `200` response of `items` (`currency`, nullable `type`, `postingCount`, `debits`, `credits`), the `400` problem and one example per selection. State that exactly one of `accountId` and `accountType` is required; verify the OpenAPI document test passes
- [x] 2.2 Implement the endpoint, sharing the period and account id checks with search; cover every scenario of `query/account-totals` with web tests checked against the document; verify `cd services/query && ./gradlew test` passes
- [x] 2.3 Create `services/query/docs/account-totals.md` (read path sequence and links) and add it to the `docs/README.md` index; add an example request to `README.md`; verify the links resolve. The request itself is checked in 3.2

## 3. Integration

- [x] 3.1 Run `./gradlew build` at the repo root and verify it passes
- [x] 3.2 Upgrade check with existing data, using a separate Compose project name, other ports and no existing volumes: start the stack from `main` and record the journal's `topUp`, `cardAuthorization`, `cardClearing` and `cardRefund` examples; rebuild `query-app` from this change, then record `cardPartialClearing`. Verify the November 2026 EUR totals through the gateway. For `accountId=int_INTERCHANGE_INCOME`: `CARD_CLEARING` 2 postings, debits 0, credits 21; `CARD_REFUND` 1, 11, 0. For `accountType=CUSTOMER`: `CARD_AUTHORIZATION` 1, 5730, 5730; `CARD_CLEARING` 2, 11460, 730; `CARD_REFUND` 1, 0, 5730; `TOP_UP` 1, 0, 10000. Verify the `README.md` request works as written apart from the port
- [x] 3.3 In that stack, insert 200,000 generated card clearings within one month directly into `query`'s database, read that month's totals by `accountId` and by `accountType`, and record both response times and query plans in the pull request; verify the `accountId` plan uses its index. Then remove only that project's containers and volumes
- [x] 3.4 Final docs check: update the `query` label in `docs/architecture/containers.md`, and verify the docs listed in the proposal match the implemented code and the container diagram is still accurate

## Workflow follow-up

- Archive the change after review.
