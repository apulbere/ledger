# Spec Delta

## ADDED Requirements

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

## MODIFIED Requirements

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
