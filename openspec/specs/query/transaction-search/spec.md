# query/transaction-search Specification

## Purpose

Lets clients find the postings that touched an account, customer or internal, or that share a reference, through the read side's REST API, using a projection that `query` builds from the journal's posting change events without touching the journal's database.

## Requirements

### Requirement: Postings ingested from change events
`query` SHALL make every posting published on `ledger.journal.transaction` searchable, including postings published before `query` first started. A posting recorded in the journal SHALL eventually become searchable; no read-your-writes guarantee is given.

#### Scenario: Recorded posting becomes searchable
- **WHEN** posting `T1` debiting `cus_A` `AVAILABLE` 5000 EUR and crediting `int_SETTLEMENT_VISA` 5000 EUR is recorded in the journal
- **THEN** `GET /accounts/cus_A/transactions` eventually returns `T1`

#### Scenario: Postings published before query started
- **GIVEN** postings were published while `query` had never run
- **WHEN** `query` starts with an empty database
- **THEN** each of those postings becomes searchable by every account it touched

### Requirement: Duplicate posting events ignored
An event for a posting `id` that `query` already holds SHALL change nothing, so a posting delivered more than once appears once in search results.

#### Scenario: Redelivered posting appears once
- **WHEN** the event for posting `T1` touching `cus_A` is consumed twice
- **THEN** `GET /accounts/cus_A/transactions` returns `T1` exactly once

### Requirement: No posting event is skipped
`query` SHALL NOT skip an event it cannot process. Ingestion of the affected partition SHALL stop and be retried until the event can be processed, so later postings become searchable only after it.

#### Scenario: Undecodable event blocks later postings
- **GIVEN** an event on `ledger.journal.transaction` that cannot be decoded is followed by posting `T2`
- **WHEN** `query` consumes the topic
- **THEN** `T2` does not become searchable while the undecodable event is not processed
- **AND** postings consumed before it remain searchable

### Requirement: Search transactions by account
`query` SHALL expose `GET /accounts/{accountId}/transactions`, returning `200` with `items`, the postings having at least one entry whose `accountId` equals `{accountId}`, and `nextCursor`. Both customer (`cus_`) and internal (`int_`) accounts SHALL be searchable. A posting SHALL appear once however many of its entries touch the account.

#### Scenario: Customer account search
- **GIVEN** `T1` touches `cus_A` and `int_SETTLEMENT_VISA`, and `T2` touches only `cus_B` and `int_BANK_NOSTRO_EUR`
- **WHEN** a client calls `GET /accounts/cus_A/transactions`
- **THEN** the response is `200` and `items` holds `T1` only

#### Scenario: Internal account search
- **GIVEN** `T1` and `T3` both credit `int_SETTLEMENT_VISA`
- **WHEN** a client calls `GET /accounts/int_SETTLEMENT_VISA/transactions`
- **THEN** `items` holds `T1` and `T3`

#### Scenario: Several entries on the account, one item
- **GIVEN** hold posting `T4` debits `cus_A` `AVAILABLE` and credits `cus_A` `HELD`
- **WHEN** a client searches `cus_A`
- **THEN** `T4` appears exactly once

#### Scenario: Account with no postings
- **WHEN** a client searches a well-formed account id that no posting touched
- **THEN** the response is `200` with empty `items` and `nextCursor` null

### Requirement: Search transactions by reference
`query` SHALL expose `GET /transactions` with a required `referenceId` query parameter, returning `200` with `items`, the postings whose `referenceId` equals it exactly, case included, whatever accounts they touched, and `nextCursor`. Item shape, ordering, `limit` and `cursor` SHALL be those of the account search. Postings ingested before this search existed SHALL be found.

#### Scenario: Postings of one card payment
- **GIVEN** a `CARD_AUTHORIZATION` posting occurred at 2026-11-21T12:30Z and a `CARD_CLEARING` posting at 2026-11-22T03:10Z, both with `referenceId` `card-7f3a9c`, and another payment has `referenceId` `card-81b2e0`
- **WHEN** a client calls `GET /transactions?referenceId=card-7f3a9c`
- **THEN** the response is `200` and `items` holds the clearing, then the authorization

#### Scenario: Postings that share no account
- **GIVEN** `T1` touches only `cus_A` and `int_SETTLEMENT_VISA`, `T2` touches only `cus_B` and `int_BANK_NOSTRO_EUR`, and both have `referenceId` `batch-17`
- **WHEN** a client searches `batch-17`
- **THEN** `items` holds both

#### Scenario: Only exact matches
- **GIVEN** a posting has `referenceId` `card-7f3a9c`
- **WHEN** a client searches `card-7f3a9` or `CARD-7F3A9C`
- **THEN** the response is `200` with empty `items` and `nextCursor` null

#### Scenario: Reference with reserved characters
- **GIVEN** a posting has `referenceId` `inv 12/A&B+ü`
- **WHEN** a client searches that value percent-encoded
- **THEN** `items` holds the posting

#### Scenario: Paging through a reference
- **GIVEN** 45 postings share a `referenceId`, several with the same `occurredAt`
- **WHEN** a client searches it with `limit=20` and follows `nextCursor` until it is null
- **THEN** it reads 20, 20 and 5 items, each posting exactly once, in search order

#### Scenario: Posting ingested before the upgrade
- **GIVEN** `query` ingested a posting before it offered this search
- **WHEN** it is upgraded and a client searches the posting's `referenceId`
- **THEN** `items` holds the posting

### Requirement: Search item shape
Each item SHALL be the recorded posting with the same shape as the journal's `201` response: `id`, `type`, `referenceId`, `occurredAt`, `postedAt`, `description`, `metadata`, all of its `entries` in line order (not only those of the searched account) and `versions`. Timestamps SHALL be RFC 3339 in UTC. `type` SHALL be null for a posting recorded without one.

#### Scenario: Item equals the recorded posting
- **WHEN** posting `T1` is recorded with a `type`, a `referenceId`, `metadata` and two entries, and later found by search
- **THEN** its item equals the journal's `201` response body for `T1`, timestamps compared as instants

#### Scenario: Entries of other accounts included
- **WHEN** FX posting `T5` touching `cus_A`, `int_FX_POSITION_EUR` and `int_FX_POSITION_USD` is found by searching `cus_A`
- **THEN** its item lists all four entries

#### Scenario: Posting recorded without a type
- **GIVEN** posting `T0` was recorded before the journal required `type`
- **WHEN** it is found by search
- **THEN** its item has `type` null

### Requirement: Search ordering
Items SHALL be ordered by `occurredAt` descending and, for equal `occurredAt`, by `id` descending. The order SHALL be stable across pages.

#### Scenario: Newest occurrence first
- **GIVEN** `cus_A` postings `T1` occurred at 2026-11-20T10:00Z and `T2` at 2026-11-21T10:00Z
- **WHEN** a client searches `cus_A`
- **THEN** `T2` comes before `T1`

#### Scenario: Backdated posting sorts by occurrence
- **GIVEN** `T2` is recorded after `T1` with an `occurredAt` earlier than `T1`'s
- **WHEN** a client searches the account they share
- **THEN** `T1` comes before `T2`

### Requirement: Currency filter
An optional `currency` query parameter (ISO 4217 alphabetic code) SHALL restrict items to postings with at least one entry for `{accountId}` in that currency.

#### Scenario: FX posting matches both currencies
- **GIVEN** FX posting `T5` debits `cus_A` in EUR and credits `cus_A` in USD, and `T1` touches `cus_A` only in EUR
- **WHEN** a client searches `cus_A` with `currency=USD`
- **THEN** `items` holds `T5` only

#### Scenario: Currency of another account does not match
- **GIVEN** `T6` touches `cus_A` only in EUR and `int_FX_POSITION_USD` in USD
- **WHEN** a client searches `cus_A` with `currency=USD`
- **THEN** `T6` is not returned

### Requirement: Occurrence time range filter
Optional `occurredFrom` (inclusive) and `occurredTo` (exclusive) query parameters, RFC 3339 timestamps, SHALL restrict items to postings whose `occurredAt` lies in that range. Either bound MAY be given alone.

#### Scenario: Bounds are inclusive-exclusive
- **GIVEN** `cus_A` postings occurred at 10:00Z, 11:00Z and 12:00Z on 2026-11-21
- **WHEN** a client searches `cus_A` with `occurredFrom=2026-11-21T10:00:00Z` and `occurredTo=2026-11-21T12:00:00Z`
- **THEN** `items` holds the 11:00Z and 10:00Z postings, in that order

#### Scenario: Empty range rejected
- **WHEN** `occurredFrom` is not before `occurredTo`
- **THEN** the response is `400` with code `INVALID_PARAMETER` and `parameter` `occurredTo`

### Requirement: Type filter
An optional `type` query parameter on the account search SHALL restrict items to postings of exactly that `type`. It SHALL combine with the other filters and with paging, and cover postings ingested before the filter existed. A well-formed type that no posting has SHALL give an empty page. A posting without a type SHALL match no `type` filter.

#### Scenario: Only the refunds
- **GIVEN** `int_INTERCHANGE_INCOME` is touched by `CARD_CLEARING` postings `T1` and `T2` and `CARD_REFUND` posting `T3`
- **WHEN** a client searches it with `type=CARD_REFUND`
- **THEN** `items` holds `T3` only

#### Scenario: Combined with currency and period
- **GIVEN** `CARD_CLEARING` postings on `cus_A` in EUR in October, in EUR in November and in USD in November, and a EUR `TOP_UP` in November
- **WHEN** a client searches `cus_A` with `type=CARD_CLEARING`, `currency=EUR` and November as the period
- **THEN** `items` holds the EUR November clearing only

#### Scenario: Postings behind a total
- **GIVEN** the totals of `int_INTERCHANGE_INCOME` for November have an EUR `CARD_CLEARING` item with `postingCount` 45
- **WHEN** a client searches that account with the same period, `currency=EUR` and `type=CARD_CLEARING`, and reads every page
- **THEN** it reads exactly 45 postings

#### Scenario: Type nobody uses
- **WHEN** a client searches an account with `type=NEVER_RECORDED`
- **THEN** the response is `200` with empty `items` and `nextCursor` null

#### Scenario: Posting ingested before the filter existed
- **GIVEN** `query` ingested a `CARD_REFUND` posting before it offered the filter
- **WHEN** it is upgraded and a client searches one of its accounts with `type=CARD_REFUND`
- **THEN** `items` holds the posting

### Requirement: Cursor paging
An optional `limit` (1–100, default 20) SHALL cap the number of items. `nextCursor` SHALL be an opaque string when more items follow, and null otherwise. Passing it as `cursor` with the same filters SHALL return the next page, with no item repeated or skipped among postings ingested before the first page was read.

#### Scenario: Walk all pages
- **GIVEN** `cus_A` has 45 postings
- **WHEN** a client searches with `limit=20` and follows `nextCursor` until it is null
- **THEN** it reads 20, 20 and 5 items, each posting exactly once, in search order

#### Scenario: Default limit
- **GIVEN** `cus_A` has 25 postings
- **WHEN** a client searches without `limit`
- **THEN** `items` holds 20 postings and `nextCursor` is not null

#### Scenario: Last page exactly full
- **GIVEN** `cus_A` has 20 postings
- **WHEN** a client searches with `limit=20`
- **THEN** `items` holds all 20 postings and `nextCursor` is null

### Requirement: Invalid search parameters rejected
A request SHALL be rejected with `400` as an RFC 9457 problem with code `INVALID_PARAMETER` and `parameter` naming the offending input when: `accountId` or `type` does not follow the journal's grammar for it, `referenceId` is missing, empty, longer than 128 characters or contains U+0000, `currency` is not three upper-case letters, a timestamp is not RFC 3339, `limit` is outside 1–100, or `cursor` was not issued by `query`.

#### Scenario: Malformed account id
- **WHEN** a client calls `GET /accounts/acct_42/transactions`
- **THEN** the response is `400` with code `INVALID_PARAMETER` and `parameter` `accountId`

#### Scenario: Limit out of range
- **WHEN** a client searches with `limit=0` or `limit=101`
- **THEN** the response is `400` with code `INVALID_PARAMETER` and `parameter` `limit`

#### Scenario: Tampered cursor
- **WHEN** a client searches with `cursor=not-a-cursor`
- **THEN** the response is `400` with code `INVALID_PARAMETER` and `parameter` `cursor`

#### Scenario: Malformed type
- **WHEN** a client searches an account with `type=card_refund`
- **THEN** the response is `400` with code `INVALID_PARAMETER` and `parameter` `type`

#### Scenario: Missing or unusable reference
- **WHEN** a client calls `GET /transactions` without `referenceId`, with an empty one, or with one of 129 characters
- **THEN** the response is `400` with code `INVALID_PARAMETER` and `parameter` `referenceId`
