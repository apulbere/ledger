# Tasks

## 1. Projection

- [ ] 1.1 Add a Liquibase changeset with rollback, listed last in `query`'s master changelog, that creates `query.internal_account_movement` as in the design ER diagram (primary key `(account_id, transaction_id, currency)`, foreign key to `query.transaction`, index on `(account_id, occurred_at)`) and fills it from the `entries` of every posting held; extend `query`'s schema test with the columns, keys and index and verify it passes
- [ ] 1.2 Write the rows during ingestion, in the posting's transaction and only when the posting was inserted, derived in SQL from the stored `entries`; verify with ingestion tests: a clearing with interchange gives one row per internal account with the same customer amounts, a partial clearing keeps the 5730 debit and 730 credit apart, an FX posting gives one row per position account in its own currency, a hold with only customer entries gives none, and a redelivered posting adds none
- [ ] 1.3 Add a migration test that stores postings (typed and untyped, partial clearing, refund, FX, internal only, several entries on one account) with the changelog as it was before 1.1, runs the rest, and compares the rows with those ingestion writes for the same postings; verify they are equal
- [ ] 1.4 Update `services/query/docs/data-model.md` and `services/query/docs/ingestion.md` from the implemented code; verify the table matches the schema test

## 2. Totals endpoint

- [ ] 2.1 Extend `services/query/query-app/src/main/openapi/openapi.yaml` first: `GET /accounts/{accountId}/totals` with an internal-only account id, `occurredFrom` and `occurredTo`, the `200` response of `items` (`currency`, nullable `type`, `postingCount`, `account` and `customers` each with `debits` and `credits`), the `400` problem and an interchange example. State that `customers` amounts must not be added across accounts, nor counts across currencies; verify the OpenAPI document test passes
- [ ] 2.2 Implement the endpoint, sharing the period and account id checks with search; cover every scenario of `query/account-totals` with web tests checked against the document, including that an `int_` id in lower case and any `cus_` id are rejected; verify `cd services/query && ./gradlew test` passes
- [ ] 2.3 Create `services/query/docs/account-totals.md` (read path sequence and links) and add it to the `docs/README.md` index; add an example request to `README.md`; verify the links resolve. The request itself is checked in 3.2

## 3. Integration

- [ ] 3.1 Run `./gradlew build` at the repo root and verify it passes
- [ ] 3.2 Upgrade check with existing data, using a separate Compose project name, other ports and no existing volumes: start the stack from `main` and record the journal's `topUp`, `cardAuthorization`, `cardClearing` and `cardRefund` examples; rebuild `query-app` from this change, then record `cardPartialClearing`. Verify through the gateway that the totals of `int_INTERCHANGE_INCOME` for November 2026 are EUR `CARD_CLEARING` (2 postings, credits 21, customers 11460 debits and 730 credits) and EUR `CARD_REFUND` (1 posting, debits 11, customers 5730 credits), and that the `README.md` request works as written apart from the port
- [ ] 3.3 In that stack, insert 200,000 generated postings on one internal account within one month directly into `query`'s database, read that month's totals, and record the response time and query plan in the pull request; verify the plan reads only that account's rows. Then remove only that project's containers and volumes
- [ ] 3.4 Final docs check: update the `query` label in `docs/architecture/containers.md`, and verify the docs listed in the proposal match the implemented code and the container diagram is still accurate

## Workflow follow-up

- Archive the change after review.
