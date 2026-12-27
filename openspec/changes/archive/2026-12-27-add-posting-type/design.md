# Design

## Context

See proposal.md for motivation. What constrains the approach:

- The posting log is append-only: a trigger rejects updates, so old rows can never be labelled.
- The connector publishes every column of the posting log. A test compares the registered Avro schema with the hand-written contract, including field order, which is the table's column order.
- `query` ignores a posting id it already holds, so replaying the topic never adds a field to a stored posting.
- `query`'s search item must equal the journal's `201` response.

## Goals / Non-Goals

**Goals:**
- One change to the write contract, carried unchanged to the read side.
- Old postings and old events stay readable.

**Non-Goals:**
- Inferring a `type` for old postings from their entries.
- A registry or list of allowed types, or rules per type.

## Decisions

### 1. `type` is an open string with a format rule
Any upper-case name is accepted, with the same grammar as the name part of an internal account id. Upstream can introduce a type without waiting for a journal release. The format rule keeps out free text and differences in case or spacing. The OpenAPI description lists the names in use, as guidance only: `CARD_AUTHORIZATION`, `CARD_CLEARING`, `CARD_REVERSAL`, `CARD_EXPIRY`, `CARD_REFUND`, `CARD_CHARGEBACK`, `TOP_UP`, `FX_CONVERSION`, `SCHEME_SETTLEMENT`.

- Alternative: a closed list. It rejects typos, but every new type needs a journal change and release.
- A badly formed `type` is `400 MALFORMED_REQUEST`, like an over-long `referenceId`: it breaks the shape of the envelope, not a ledger rule.

### 2. Nullable column, with new rows forced to have a value
The column is added at the end of the table as nullable text, plus a `CHECK (type IS NOT NULL)` constraint declared `NOT VALID`: Postgres skips existing rows and enforces it on every new one. The rule then holds even for writes that bypass the API, which matters in a table that cannot be corrected.

- Alternative: default old rows to `UNKNOWN`. Rejected: it puts a value in the log that no client sent and that the API does not accept.
- Alternative: a `NOT NULL ... NOT VALID` constraint. Rejected: it can mark the column as required in the catalog, and the connector could then publish a field that is not nullable.
- The format is checked by the API only, so changing it later needs no migration.

### 3. The event field is an optional string, last in the record
Last because the column is last (see Context). Optional with a null default, so new readers accept old events and old readers ignore the field. Alternative: an Avro enum. Rejected: the connector derives the schema from a text column, and the set of types is open.

### 4. `query` passes the value through
`query` stores the text as received and documents it as a nullable string, so a new type needs no change there either. Alternative: check the format again on ingestion. Rejected: a failed check would block ingestion, which never skips an event.

### 5. Clearing examples post settlement net of interchange
The examples credit settlement with what is owed to VISA and interchange income with the rest, so entries stay balanced and need no journal rule. Interchange is the amount upstream sends; the ledger does not calculate it. `mcc` is in the examples' metadata, as on the authorization.

### Data model

`journal` (posting log):

```mermaid
erDiagram
    TRANSACTION {
        uuid id PK
        text idempotency_key UK
        text reference_id
        timestamptz occurred_at
        timestamptz posted_at
        text description
        jsonb metadata
        jsonb entries
        jsonb versions
        text type "null only on postings recorded before it was required"
    }
```

`query` (posting projection):

```mermaid
erDiagram
    TRANSACTION {
        uuid id PK
        text reference_id
        timestamptz occurred_at
        timestamptz posted_at
        text description
        jsonb metadata
        jsonb entries
        jsonb versions
        text type "as received; null when the journal has none"
    }
    ACCOUNT_TRANSACTION {
        text account_id PK
        uuid transaction_id PK,FK
        timestamptz occurred_at
        char_3_array currencies
    }
    TRANSACTION ||--|{ ACCOUNT_TRANSACTION : "one row per distinct account in entries"
```

## Risks / Trade-offs

- [`query` still on the old version stores new postings without their `type`, permanently] → Deploy `query` first. If it happens, rebuild: empty `query`'s database and start a new consumer group.
- [Clients break when the journal is deployed: the old journal rejects `type`, the new one requires it] → Switch clients and journal together. The repository contains no client other than tests and examples.
- [A misspelt but well-formed type, such as `CARD_CLEARNG`, is recorded for good and splits later totals] → Accepted in exchange for adding types freely. Totals per type show every type they find, so a stray name appears as its own row instead of being lost.
- [A client can send the wrong type for its entries] → Accepted. Rules per type can be added later without changing the contract.

## Migration Plan

1. Deploy `query`: it adds its column and reads old events with a null `type`.
2. Deploy `journal` together with clients that send `type`. Its changeset adds the column; the connector picks it up on the next posting and registers a compatible schema.

Rollback: before step 2, roll back `query` freely. After step 2, roll back the journal application only together with its changeset, because the constraint makes the old version's inserts fail; that drops the types recorded so far from the log, while their events keep them.
