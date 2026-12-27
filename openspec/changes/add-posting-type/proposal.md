# Proposal

## Why

A posting does not say what it is: an authorization, a clearing and a refund differ only in free-text `description` and in the shape of their entries, and some cases (reversal or expiry, refund or chargeback) can have identical entries. Totals per kind of activity, starting with interchange income, need a reliable label, and recorded postings cannot be edited later, so the label has to be required before more postings are recorded.

## What Changes

- **BREAKING** `POST /transactions` requires a new field `type`: an upper-case name such as `CARD_CLEARING`, 3 to 64 characters. Any well-formed name is accepted, so a new type needs no release. A missing or badly formed `type` is rejected with `400 MALFORMED_REQUEST`.
- The OpenAPI document lists the names to use for the events known today.
- The journal stores `type`, returns it in the `201` response and publishes it in the posting change event.
- `query` stores `type` and returns it on every search item.
- Postings recorded before this change have no `type`: it is null in their events and search items.
- The journal's OpenAPI examples all carry a `type`. The two clearing examples now split interchange from settlement (`HELD` debited, `int_SETTLEMENT_VISA` credited net, `int_INTERCHANGE_INCOME` credited) and a new example shows a refund that returns interchange.
- Out of scope: a list of allowed types, checking that entries fit the `type`, filtering search by `type`, totals, and labelling old postings.

## Capabilities

### New Capabilities
<!-- none -->

### Modified Capabilities
- `journal/transaction-posting`: a posting requires a well-formed `type` and the response returns it.
- `journal/change-events`: the posting event carries `type`, null for postings recorded without one.
- `query/transaction-search`: a search item carries `type`, null for postings recorded without one.

## Impact

- `services/journal/journal-app`: OpenAPI document, request parsing and validation, one Liquibase changeset, response, tests.
- `services/journal/journal-events`: a new optional last field in `TransactionPosted.avsc`; compatible in both directions.
- `services/query/query-app`: OpenAPI document, one Liquibase changeset, ingestion, search response, tests.
- Every client that records postings must send `type` as soon as the new journal is deployed; the current journal rejects the field.
- Deployment order matters: `query` before `journal` (see design.md).
- Debezium connector, Kafka topics, gateway and `docker-compose.yml`: no change.

## Docs impact

- System: none, no container or connection between containers changes.
- Component: update `services/journal/docs/data-model.md` and `services/query/docs/data-model.md` with the `type` column.
