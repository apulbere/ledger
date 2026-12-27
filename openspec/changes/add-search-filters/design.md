# Design

## Context

See proposal.md for motivation. What constrains the approach:

- Account search reads one row per posting and account from an index in search order, so a page costs the same however large the account is. The posting's type is not in that index.
- `reference_id` is stored on the posting without an index. It is optional, not unique, free text of up to 128 characters, and the journal does not check its form.
- A posting id already held changes nothing on replay, so what older postings lack must be filled in by the migration.

## Goals / Non-Goals

**Goals:**
- Both searches read a page straight from an index, for rare types on busy accounts too.
- One definition of item, order and paging for both searches.

**Non-Goals:**
- Knowing what a reference means. "These postings are one card payment" belongs to the caller.
- An oldest-first order. A caller tracing a payment reverses the few postings it gets.

## Decisions

### 1. Search by reference is its own endpoint
`GET /transactions?referenceId=` looks across accounts, so it does not belong under one account. `referenceId` is required: without it the request would list the whole ledger.

- Alternative: a `referenceId` filter on account search. Rejected: the caller must already know an account, and postings of the same reference on other accounts stay hidden.
- Alternative: `/references/{referenceId}/transactions`. Rejected: references are free text and may contain `/`, which is awkward in a path.
- The currency, period and type filters are left out: a reference usually links a handful of postings.

### 2. The type is copied to the account index
The account index gets the posting's type and a second index that starts with account and type. A filtered page then reads only matching rows.

- Alternative: filter on the posting while walking the account. Rejected: finding a few refunds on an account with hundreds of thousands of clearings would read every posting in between.
- Alternative: search the entry rows, which already have account, type and time. Rejected: a posting can have several entries on one account, so pages would need duplicates removed.

### 3. Types are checked for form, not against a list
The journal accepts any well-formed name, so an unknown one gives an empty page. A malformed one can never match and is rejected, which exposes mistakes such as lower case.

### 4. References are checked only for what cannot be stored
Exact comparison needs no format rule. Empty references are rejected although the journal accepts them, because an empty parameter is far more likely a client mistake.

### Data model

```mermaid
erDiagram
    TRANSACTION {
        uuid id PK
        text reference_id "indexed with occurred_at and id, in search order; only when present"
        timestamptz occurred_at
        timestamptz posted_at
        text description
        jsonb metadata
        jsonb entries
        jsonb versions
        text type
    }
    ACCOUNT_TRANSACTION {
        text account_id PK
        uuid transaction_id PK,FK
        timestamptz occurred_at
        char_3_array currencies
        text type "new: copied from the posting, indexed after account_id in search order; null when it has none"
    }
    TRANSACTION ||--|{ ACCOUNT_TRANSACTION : "one row per distinct account in entries"
```

### Read path

```mermaid
sequenceDiagram
    participant C as Client
    participant Q as query
    participant DB as Postgres
    C->>Q: search by account with optional filters, or by reference, optional cursor
    Q->>Q: check each parameter, decode cursor
    alt invalid
        Q-->>C: 400 problem naming the parameter
    end
    alt by account
        Q->>DB: scan the account index, or the account and type index when a type is given
    else by reference
        Q->>DB: scan the reference index
    end
    Note over Q,DB: same order, cursor and one-row-more rule for both
    Q-->>C: 200 page, next cursor only if more follow
```

## Risks / Trade-offs

- [A reference returns postings of every customer it touches, with no authentication] → Accepted for now: account search already returns any customer's postings to any caller. It must be covered when authentication is added.
- [Upstream may reuse a reference for unrelated postings] → Accepted: the journal defines it as not unique. The caller sees the types, times and accounts.
- [A cursor from one search is accepted by the other] → Harmless: it only sets the position where the page starts, as with changed filters today.
- [The migration updates every account index row and builds two indexes, delaying the first start on a large database] → Accepted. It runs once, before ingestion starts.
- [An old instance still ingesting while the new one migrates could write index rows without a type, which the filter would miss] → Stop the old instance first; Compose already replaces it. If it happens, rebuild `query`'s database from the topics.
- [One more index entry per posting and account, and one per posting with a reference] → Accepted for reads that do not depend on account size.

## Migration Plan

Deploy `query`. Its changesets add the column, copy the type of the postings held and build both indexes before ingestion resumes. Rollback: the old version ignores the column and the indexes. After running the old version again, repeat the copy so the postings it ingested get their type.
