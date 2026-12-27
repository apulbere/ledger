# Tasks

## 1. Event contract and read side

- [x] 1.1 Add `type` (`["null", "string"]`, default null, with a doc line) as the last field of `services/journal/journal-events/src/main/avro/TransactionPosted.avsc`; add a case to `query`'s event decoding tests that decodes an event written with the previous schema (no `type`) to a null `type`; verify that test passes
- [x] 1.2 Add a Liquibase changeset with rollback adding nullable `type text` to `query.transaction`, listed last in `query`'s master changelog; update `query`'s schema test and verify it passes
- [x] 1.3 In `services/query/query-app/src/main/openapi/openapi.yaml`, add `type` to `Posting` as a required, nullable string, and to the response example; store `type` on ingestion and return it on search items; add a `type` to `query`'s test fixtures and `FX_CONVERSION` to `journal-fx-posting-201.json`; verify the "item equals the recorded posting" test passes and a new test shows an event without `type` found by search with `type` null
- [x] 1.4 Update `services/query/docs/data-model.md` with the `type` column from the implemented changeset; verify it matches the schema test

## 2. Journal

- [x] 2.1 Update `services/journal/journal-app/src/main/openapi/openapi.yaml` first: a `PostingType` string schema with the format from the spec and the names from design decision 1 in its description, required on `PostingRequest` and `Posting`; verify the OpenAPI document test passes
- [x] 2.2 Update the request examples in the same document: `topUp` `TOP_UP`, `cardAuthorization` `CARD_AUTHORIZATION`, `cardClearing` and `cardPartialClearing` `CARD_CLEARING`, `authorizationReversal` `CARD_REVERSAL` (its text says an expiry uses `CARD_EXPIRY`), `fxConversion` `FX_CONVERSION`. Split interchange out of the clearings (5730 = 5719 settlement + 11 interchange; partial 5000 = 4990 + 10) with `mcc` in their metadata, and add `cardRefund` (`CARD_REFUND`: customer `AVAILABLE` credited 5730, settlement debited 5719, interchange debited 11, same `referenceId`). Checked by 2.4
- [x] 2.3 Add a Liquibase changeset with rollback adding nullable `type text` to `journal.transaction` and a `CHECK (type IS NOT NULL)` constraint marked `NOT VALID`, listed last in the journal's master changelog; extend the schema test: the column is last and nullable, an insert without `type` is rejected; add a migration test that a posting recorded before the changeset survives it with a null `type`; verify both pass
- [x] 2.4 Accept, require, store and return `type`; add it to the journal's test fixtures and request bodies; cover every scenario of the "Posting type" requirement, including the length limits, the number 1, lower case, `null` and a type never used before; verify `cd services/journal && ./gradlew test` passes, including the test that posts every OpenAPI example
- [x] 2.5 Extend the change event tests: a recorded posting's event carries its `type`, and the registered schema still matches the contract; verify they pass against the real connector
- [x] 2.6 Update `services/journal/docs/data-model.md` with the `type` column from the implemented changeset; verify it matches the schema test

## 3. Integration

- [x] 3.1 Run `./gradlew build` at the repo root and verify it passes
- [x] 3.2 Upgrade check with existing data, using a separate Compose project name and no existing volumes: start the stack from `main` and record a top-up; then rebuild `query-app`, then `journal-app`, from this change. Verify through the gateway that the old top-up is found with `type` null, that a posting without `type` gives `400`, that the `cardAuthorization`, `cardClearing` and `cardRefund` examples are recorded and found with their types, and that the connector is still running; then remove only that project's containers and volumes
- [x] 3.3 Final docs check: both data model docs match the implemented code, the `docs/README.md` index needs no new entry, and the container diagram in `docs/architecture/containers.md` is still accurate

## Workflow follow-up

- Archive the change after review.
