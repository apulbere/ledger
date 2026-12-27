# Data model

Behaviour: [transaction-search](../../../openspec/specs/query/transaction-search/spec.md), [account-balances](../../../openspec/specs/query/account-balances/spec.md), [account-totals](../../../openspec/specs/query/account-totals/spec.md). Tables: [changelog](../query-app/src/main/resources/db/changelog/db.changelog-master.yaml). Source events: [Avro](../../journal/journal-events/src/main/avro/).

```mermaid
erDiagram
    TRANSACTION {
        uuid id PK "posting id; a redelivered posting hits it and is ignored"
        text reference_id "indexed when present, in search order; not unique, links related postings"
        timestamptz occurred_at
        timestamptz posted_at
        text description
        jsonb metadata
        jsonb entries "event text as is: the journal's REST shape, all accounts"
        jsonb versions
        text type "as received, unchecked: a rejected value would block ingestion; null when the journal has none, and replay never fills it"
    }
    ACCOUNT_TRANSACTION {
        text account_id PK "customer and internal accounts"
        uuid transaction_id PK,FK
        timestamptz occurred_at "copied from the posting: order, range and cursor in one index"
        char_3_array currencies "this account's currencies in the posting: one row per posting keeps unfiltered search distinct-free"
        text type "copied from the posting: a rare type on a busy account is still one index range"
    }
    TRANSACTION_ENTRY {
        uuid transaction_id PK,FK
        int line PK "position in the posting, from 1"
        text account_id "customer and internal accounts; indexed with occurred_at"
        text account_type "CUSTOMER or INTERNAL; indexed with occurred_at"
        text bucket "AVAILABLE or HELD, null for internal accounts; entries are kept as recorded, not summed per account, so it is not lost"
        text direction "DEBIT or CREDIT"
        bigint amount "minor units"
        char currency
        timestamptz occurred_at "copied from the posting: selection and period in one index"
        text type "copied from the posting"
    }
    BALANCE_VERSION {
        text account_id PK "customer accounts only"
        char currency PK
        bigint version PK "every version kept; current balance is the highest"
        bigint available_debit
        bigint available_credit
        bigint held_debit
        bigint held_credit
        uuid last_transaction_id "indexed: balances right after a posting; no FK, the two topics are not ordered"
    }
    TRANSACTION ||--|{ ACCOUNT_TRANSACTION : "one row per distinct account in entries"
    TRANSACTION ||--|{ TRANSACTION_ENTRY : "one row per entry in entries"
    TRANSACTION ||..o{ BALANCE_VERSION : "produced"
```
