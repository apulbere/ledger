# Design

## Context

See proposal.md for motivation. What constrains the approach:

- The posting projection holds amounts only inside its `entries` JSON. The account index has the occurrence time but no amounts.
- A posting and its account index rows are written in one transaction, and a posting id already held changes nothing. Anything written in that transaction is counted once.
- For the same reason, replaying the topics over a filled database adds nothing, so a new projection cannot be filled that way.
- Only customer entries carry a bucket, and a clearing touches both buckets when part of a hold is released.

## Goals / Non-Goals

**Goals:**
- Totals that match the postings search returns, for any period.
- An endpoint that knows nothing about interchange or cards.

**Non-Goals:**
- Precomputed totals.
- Interpreting the result: "net customer debits are purchases" holds for interchange, not for a bank account, and belongs to the caller.

## Decisions

### 1. One row per posting, internal account and currency, summed on request
Each row has the account's and the customers' debits and credits for one posting. A late posting lands in its own period with no recalculation, any start and end time works, and every total can be traced to its rows.

- Alternative: running totals per account, currency, type and day. Rejected for now: periods would be limited to whole UTC days, and every card payment would update the same row. It can be added later behind the same endpoint.
- Alternative: read amounts from the `entries` JSON on every request. Rejected: it needs no table, but unpacks every posting of the period each time.
- Alternative: add amounts to the account index. Rejected: that index has one row per account whatever the currencies, which search relies on.

### 2. Customer amounts are stored on the row
They are fixed when the posting is recorded, since postings never change. Storing them keeps a request to one table. A posting that touches several internal accounts repeats its customer amounts on each, so they must not be added across accounts; the contract says so.

### 3. Ingestion and backfill derive rows the same way
Both compute the rows in SQL from the stored `entries`: the migration for every posting held, ingestion for the one just inserted, in the same transaction. A test runs both over the same postings and compares the rows.

### 4. Debits and credits stay separate, without buckets
A net would hide how much was reversed within a type. Buckets would not separate refunds from released holds, because both credit `AVAILABLE`.

### 5. Internal accounts only
For a customer, moving money between its own buckets counts as both a debit and a credit, so the sums would mislead. Rejecting `cus_` ids now leaves room to add a proper answer later.

### 6. Sums that do not fit a 64-bit integer fail
Sums are computed at full precision and converted at the end, so an overflow is an error rather than a wrong total. It takes more than 9,000 postings of the maximum amount in one item.

### Data model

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
        text type
    }
    INTERNAL_ACCOUNT_MOVEMENT {
        text account_id PK "internal accounts only"
        uuid transaction_id PK,FK
        char currency PK
        timestamptz occurred_at "copied from the posting; indexed after account_id for the period"
        text type "copied from the posting; null when it has none"
        bigint debit "this account's entries"
        bigint credit
        bigint customer_debit "all customer entries of the posting in this currency, both buckets; repeated on each internal account"
        bigint customer_credit
    }
    TRANSACTION ||--o{ INTERNAL_ACCOUNT_MOVEMENT : "one row per internal account and currency in entries"
```

### Read path

```mermaid
sequenceDiagram
    participant C as Client
    participant Q as query
    participant DB as Postgres
    C->>Q: totals of an internal account, optional period
    Q->>Q: check each parameter
    alt invalid
        Q-->>C: 400 problem naming the parameter
    end
    Q->>DB: sum the account's rows in the period by currency and type
    Note over Q,DB: one statement, so all items see the same postings
    Q-->>C: 200 items
```

## Risks / Trade-offs

- [A request without a period reads every row of a busy account] → Accepted: same rules as search. The integration task measures a large month; running totals (decision 1) are the fallback.
- [The backfill reads every posting held and delays the first start on a large database] → Accepted. It runs once, before ingestion starts.
- [An old instance still ingesting while the new one migrates could store postings without rows] → Stop the old instance first; Compose already replaces it. If it happens, rebuild `query`'s database from the topics.
- [Purchases that earned no interchange have no interchange entry, so they are not in that account's totals] → Accepted. The same request on the settlement account includes them.
- [Ingestion writes more rows per posting] → One more insert in the same transaction, only for postings with internal accounts.

## Migration Plan

Deploy `query`. Its changeset creates the table, fills it from the postings held and adds the index before ingestion resumes. Rollback: drop the table; nothing else depends on it, and the old version ignores it. After running the old version again, recreate the table through the changeset so the postings it ingested are filled in.
