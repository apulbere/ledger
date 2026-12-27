# Proposal

## Why

`query` can list the postings that touched an account but cannot add them up, so "how much interchange did we earn in November?" or "how much did customers spend by card?" means paging through every posting and summing them in the client. Every posting now has a `type`, so totals per type can answer such questions without the ledger knowing about any one of them.

## What Changes

- `query` exposes `GET /totals`: the debits, credits and number of postings of one account (`accountId`) or of all accounts of one type (`accountType`: `CUSTOMER` or `INTERNAL`), with an optional `occurredFrom`/`occurredTo` period that follows the same rules as transaction search.
- The response has one row per currency and posting type. Amounts stay in minor units and are never added across currencies.
- `query` keeps one row per posting, account and currency with these amounts, written together with the posting. Postings already held are filled in by the migration.
- Out of scope: balances, totals per bucket, grouping by metadata such as `mcc`, computing rates or averages, filtering by `type` or `currency`, and search by `referenceId`.

## Capabilities

### New Capabilities
- `query/account-totals`: totals of an account, or of all accounts of a type, over a period, per currency and posting type.

### Modified Capabilities
<!-- none: ingestion and search keep their behaviour -->

## Impact

- `services/query/query-app`: OpenAPI document, one Liquibase changeset with a backfill, ingestion, a new read endpoint, tests.
- `README.md`: an example request.
- Journal, event contract, connector, gateway and `docker-compose.yml`: no change.

## Docs impact

- System: update `docs/architecture/containers.md`, where the label of `query` lists what it serves; no container or connection changes.
- Component: create `services/query/docs/account-totals.md`; update `services/query/docs/data-model.md` and `services/query/docs/ingestion.md` with the new projection.
