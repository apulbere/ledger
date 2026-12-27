# Spec Delta

## Purpose

Lets clients read how much moved on an internal account over a period, per currency and posting type, together with what customers paid and received in those same postings, so income can be compared with the activity that produced it.

## ADDED Requirements

### Requirement: Totals of an internal account
`query` SHALL expose `GET /accounts/{accountId}/totals` for internal accounts, returning `200` with `items`: one item per `currency` and posting `type` found on the account's entries. Each item SHALL carry `postingCount` and, under `account`, the sums of the account's `debits` and `credits`. Amounts SHALL be minor units, 0 when there are none, and SHALL never be added across currencies.

#### Scenario: Interchange by type
- **GIVEN** two `CARD_CLEARING` postings credit `int_INTERCHANGE_INCOME` 11 EUR and 10 EUR, and one `CARD_REFUND` posting debits it 10 EUR
- **WHEN** a client calls `GET /accounts/int_INTERCHANGE_INCOME/totals`
- **THEN** `items` holds EUR `CARD_CLEARING` with `postingCount` 2 and `account` debits 0 and credits 21
- **AND** EUR `CARD_REFUND` with `postingCount` 1 and `account` debits 10 and credits 0

#### Scenario: Currencies kept apart
- **GIVEN** `CARD_CLEARING` postings credit the account 11 EUR and 20 USD
- **WHEN** a client reads its totals
- **THEN** EUR and USD are separate items with credits 11 and 20

#### Scenario: Several entries on the account in one posting
- **GIVEN** one posting credits the account 100 EUR and debits it 30 EUR
- **WHEN** a client reads its totals
- **THEN** the item has `postingCount` 1, `account` debits 30 and credits 100

#### Scenario: Posting without a type
- **GIVEN** a posting on the account was recorded before `type` was required
- **WHEN** a client reads its totals
- **THEN** the posting is counted in an item whose `type` is null

#### Scenario: No postings
- **WHEN** a client reads the totals of a well-formed internal account that no posting touched in the period
- **THEN** the response is `200` with empty `items`

### Requirement: Customer amounts of the same postings
Each item SHALL carry, under `customers`, the sums of `debits` and `credits` of all customer entries, in the item's currency and in either bucket, of exactly the postings the item counts. Both SHALL be 0 when those postings have no customer entry in that currency.

#### Scenario: Purchase amount of a partial clearing
- **GIVEN** a `CARD_CLEARING` posting debits `cus_A` `HELD` 5730 EUR, credits `cus_A` `AVAILABLE` 730 EUR, credits `int_SETTLEMENT_VISA` 4990 EUR and credits `int_INTERCHANGE_INCOME` 10 EUR
- **WHEN** a client reads the totals of `int_INTERCHANGE_INCOME`
- **THEN** the item has `customers` debits 5730 and credits 730, a net purchase of 5000

#### Scenario: Postings that do not touch the account are left out
- **GIVEN** a `TOP_UP` posting credits `cus_A` 10000 EUR and debits `int_BANK_NOSTRO_EUR`
- **WHEN** a client reads the totals of `int_INTERCHANGE_INCOME`
- **THEN** the 10000 EUR is in no item

#### Scenario: Posting without customers
- **GIVEN** a `SCHEME_SETTLEMENT` posting debits `int_SETTLEMENT_VISA` and credits `int_BANK_NOSTRO_EUR`
- **WHEN** a client reads the totals of `int_SETTLEMENT_VISA`
- **THEN** its item has `customers` debits 0 and credits 0

#### Scenario: Customer amounts in another currency are left out
- **GIVEN** an FX posting debits `cus_A` 10000 EUR, credits `int_FX_POSITION_EUR` 10000 EUR, debits `int_FX_POSITION_USD` 11000 USD and credits `cus_A` 11000 USD
- **WHEN** a client reads the totals of `int_FX_POSITION_EUR`
- **THEN** the only item is EUR, with `customers` debits 10000 and credits 0

### Requirement: Totals period
Optional `occurredFrom` (inclusive) and `occurredTo` (exclusive) query parameters, RFC 3339 timestamps, SHALL restrict the totals to postings whose `occurredAt` lies in that range. Either bound MAY be given alone; without bounds every posting on the account is counted.

#### Scenario: One month
- **GIVEN** postings on the account occurred at 2026-10-31T23:59:59Z, 2026-11-01T00:00:00Z, 2026-11-30T23:59:59Z and 2026-12-01T00:00:00Z
- **WHEN** a client reads the totals with `occurredFrom=2026-11-01T00:00:00Z` and `occurredTo=2026-12-01T00:00:00Z`
- **THEN** exactly the two November postings are counted

#### Scenario: Late posting counts in the period it occurred
- **GIVEN** the November totals were read, and a posting with `occurredAt` in November is recorded in December
- **WHEN** the November totals are read after it is ingested
- **THEN** they include it

### Requirement: Totals order
Items SHALL be ordered by `currency`, then by `type`, both ascending, with a null `type` last within its currency.

#### Scenario: Stable order
- **GIVEN** the account has EUR postings of type `CARD_REFUND`, `CARD_CLEARING` and none, and USD postings of type `CARD_CLEARING`
- **WHEN** a client reads its totals
- **THEN** the items are EUR `CARD_CLEARING`, EUR `CARD_REFUND`, EUR null, USD `CARD_CLEARING`

### Requirement: Totals agree with ingested postings
Totals SHALL include every posting that transaction search returns for the same account and period, each counted once however often its event is delivered. This SHALL include postings ingested before totals existed. No read-your-writes guarantee is given for a posting just recorded in the journal.

#### Scenario: Redelivered posting counted once
- **WHEN** the event of a posting crediting the account 11 EUR is consumed twice
- **THEN** its item has `postingCount` 1 and credits 11

#### Scenario: Postings ingested before totals existed
- **GIVEN** `query` ingested postings on the account before it offered totals
- **WHEN** it is upgraded and a client reads the totals
- **THEN** those postings are counted, with the same result as if they had been ingested after the upgrade

### Requirement: Invalid totals parameters rejected
A request SHALL be rejected with `400` as an RFC 9457 problem with code `INVALID_PARAMETER` and `parameter` naming the offending input when: `accountId` is not a well-formed internal account id, a timestamp is not RFC 3339, or `occurredFrom` is not before `occurredTo` (naming `occurredTo`).

#### Scenario: Customer account rejected
- **WHEN** a client calls the totals of a well-formed `cus_` account
- **THEN** the response is `400` with code `INVALID_PARAMETER` and `parameter` `accountId`

#### Scenario: Malformed account id rejected
- **WHEN** a client calls `GET /accounts/int_settlement/totals`
- **THEN** the response is `400` with code `INVALID_PARAMETER` and `parameter` `accountId`

#### Scenario: Empty period rejected
- **WHEN** `occurredFrom` equals `occurredTo`
- **THEN** the response is `400` with code `INVALID_PARAMETER` and `parameter` `occurredTo`

#### Scenario: Malformed timestamp rejected
- **WHEN** `occurredFrom` is `2026-11`
- **THEN** the response is `400` with code `INVALID_PARAMETER` and `parameter` `occurredFrom`
