# Design

## Context

See proposal.md for motivation. What constrains the approach:

- The posting projection holds amounts only inside its `entries` JSON. The account index has the occurrence time but no amounts.
- A posting and its account index rows are written in one transaction, and a posting id already held changes nothing. Anything written in that transaction is counted once.
- For the same reason, replaying the topics over a filled database adds nothing, so a new projection cannot be filled that way.
- `type` is an open name that the journal does not check against the entries.

## Goals / Non-Goals

**Goals:**
- Totals that match the postings search returns, for any period.
- An endpoint that knows nothing about cards or interchange.

**Non-Goals:**
- Precomputed totals.
- Interpreting the result. "Net customer debits of `CARD_CLEARING` are purchases" belongs to the caller.

## Decisions

### 1. Select by account or by account type, always split by posting type
Both selections return the same simple rows. The posting type separates purchases from top-ups and holds, so a caller can combine two requests: interchange earned from the interchange account, and purchases from the `CARD_CLEARING` row of all customers.

- Alternative: return, next to an account's totals, the customer amounts of the same postings. Rejected: it answers the interchange question in one request but builds that question into the endpoint. It would not depend on the type being right, which this design accepts (see Risks).
- Alternative: filters for `type` and `currency`. Left out: the rows are already split by both.
- `accountId` is a query parameter, not a path segment, so both selections share one endpoint.

### 2. One row per posting entry, summed on request
A late posting lands in its own period with no recalculation, any start and end time works, and every total can be traced to its rows. Keeping the entries as recorded, with bucket and direction, also serves later questions such as totals per bucket.

- Alternative: one row per posting, account and currency with debit and credit sums. Rejected: fewer rows for holds and partial clearings, but the bucket is lost and it adds a concept the journal does not have.
- Alternative: running totals per account, currency, type and day. Rejected for now: periods would be limited to whole UTC days, and every card payment would update the same row. It can be added later behind the same endpoint.
- Alternative: read amounts from the `entries` JSON on every request. Rejected: it needs no table, but unpacks every posting of the period each time.
- Alternative: add amounts to the account index. Rejected: that index has one row per account whatever the currencies, which search relies on.

### 3. Ingestion and backfill derive rows the same way
Both compute the rows in SQL from the stored `entries`: the migration for every posting held, ingestion for the one just inserted, in the same transaction. A test runs both over the same postings and compares the rows.

### 4. Postings are counted distinct
One posting can have several selected rows, such as a hold on one customer or a transfer between two. Counting rows would count it twice.

### 5. Debits and credits stay separate, without buckets
A net would hide how much was reversed within a type. The response leaves buckets out, although the rows keep them: a hold has its own type, where moving money between buckets shows as equal debits and credits.

### 6. Sums that do not fit a 64-bit integer fail
Sums are computed at full precision and converted at the end, so an overflow is an error rather than a wrong total. It takes more than 9,000 entries of the maximum amount in one item.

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
    TRANSACTION_ENTRY {
        uuid transaction_id PK,FK
        int line PK "position in the posting, from 1"
        text account_id "customer and internal accounts; indexed with occurred_at"
        text account_type "CUSTOMER or INTERNAL; indexed with occurred_at"
        text bucket "AVAILABLE or HELD; null for internal accounts"
        text direction "DEBIT or CREDIT"
        bigint amount "minor units"
        char currency
        timestamptz occurred_at "copied from the posting: selection and period in one index"
        text type "copied from the posting"
    }
    TRANSACTION ||--|{ TRANSACTION_ENTRY : "one row per entry in entries"
```

### Read path

```mermaid
sequenceDiagram
    participant C as Client
    participant Q as query
    participant DB as Postgres
    C->>Q: totals of one account or one account type, optional period
    Q->>Q: check each parameter, exactly one selection
    alt invalid
        Q-->>C: 400 problem naming the parameter
    end
    Q->>DB: sum the selected rows in the period by currency and type
    Note over Q,DB: one statement, so all items see the same postings
    Q-->>C: 200 items
```

## Risks / Trade-offs

- [A posting recorded with the wrong type lands in the wrong row, for good] → Accepted: separating activities is what `type` is for. The posting is still in the totals, and an unexpected type on an account, such as `TOP_UP` on interchange income, is visible to the caller.
- [A caller combining two requests can see a posting in one and not the other] → Accepted: only postings ingested between the two requests differ, which is rare for a finished period.
- [`accountType` reads every row of that type in the period, and a request without a period reads all of them] → Accepted. The integration task measures a large month; running totals (decision 2) are the fallback.
- [The backfill reads every posting held and delays the first start on a large database] → Accepted. It runs once, before ingestion starts.
- [An old instance still ingesting while the new one migrates could store postings without rows] → Stop the old instance first; Compose already replaces it. If it happens, rebuild `query`'s database from the topics.
- [Ingestion writes more rows per posting] → One more insert statement in the same transaction.

## Migration Plan

Deploy `query`. Its changeset creates the table, fills it from the postings held and adds the indexes before ingestion resumes. Rollback: drop the table; nothing else depends on it, and the old version ignores it. After running the old version again, recreate the table through the changeset so the postings it ingested are filled in.
