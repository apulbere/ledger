# Proposal

## Why

Totals say how much moved, but not which postings are behind a number or what happened to one payment. Account search cannot show only the refunds of a month, and the postings of one card payment, which share a `referenceId`, cannot be read together: a client has to know an account they touched and page through everything on it.

## What Changes

- `query` exposes `GET /transactions?referenceId=`: every posting recorded with exactly that `referenceId`, whatever accounts it touched, with the same items, order and paging as account search.
- `GET /accounts/{accountId}/transactions` accepts an optional `type`, which keeps only postings of that type and combines with the existing filters.
- `query` indexes postings by `referenceId`, and copies the posting type to its account index. Postings already held are covered by the migration.
- Out of scope: other filters on the `referenceId` search, several types in one request, partial or case-insensitive matches, search by metadata or description, and oldest-first order.

## Capabilities

### New Capabilities
<!-- none -->

### Modified Capabilities
- `query/transaction-search`: adds search by `referenceId` and a `type` filter on account search, and extends the rejected parameters to both.

## Impact

- `services/query/query-app`: OpenAPI document, two Liquibase changesets, ingestion of the account index, search, tests.
- `README.md`: an example request.
- Existing requests and responses keep working unchanged.
- Journal, event contract, connector, gateway and `docker-compose.yml`: no change.

## Docs impact

- System: none, `query` already shows transaction search and no container or connection changes.
- Component: update `services/query/docs/transaction-search.md` with the second way to search, and `services/query/docs/data-model.md` with the new column and indexes.
