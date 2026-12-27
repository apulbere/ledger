# Proposal

## Why

`query` can list the postings that touched an account but cannot add them up, so "how much interchange did we earn in November?" means paging through every posting and summing them in the client. Income is also only half the answer: the effective rate and the average ticket need what customers paid in those same postings, and no internal account holds that amount.

## What Changes

- `query` exposes `GET /accounts/{accountId}/totals` for internal (`int_`) accounts, with an optional `occurredFrom`/`occurredTo` period that follows the same rules as transaction search.
- The response has one row per currency and posting type: the number of postings, the debits and credits on the account, and the debits and credits on customer accounts in those same postings and currency.
- Amounts stay in minor units and are never added across currencies.
- `query` keeps one row per posting, internal account and currency with these amounts, written together with the posting. Postings already held are filled in by the migration.
- Out of scope: customer accounts, balances, grouping by metadata such as `mcc`, computing rates or averages, filtering by `type`, and search by `referenceId`.

## Capabilities

### New Capabilities
- `query/account-totals`: totals of an internal account over a period, per currency and posting type, with the customer amounts of the same postings.

### Modified Capabilities
<!-- none: ingestion and search keep their behaviour -->

## Impact

- `services/query/query-app`: OpenAPI document, one Liquibase changeset with a backfill, ingestion, a new read endpoint, tests.
- `README.md`: an example request.
- Journal, event contract, connector, gateway and `docker-compose.yml`: no change.

## Docs impact

- System: update `docs/architecture/containers.md`, where the label of `query` lists what it serves; no container or connection changes.
- Component: create `services/query/docs/account-totals.md`; update `services/query/docs/data-model.md` and `services/query/docs/ingestion.md` with the new projection.
