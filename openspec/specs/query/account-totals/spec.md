# query/account-totals Specification

## Purpose

Lets clients read how much was debited and credited over a period on one account, or on all customer or internal accounts together, per currency and posting type, without paging through the postings.

## Requirements

### Requirement: Totals per currency and posting type
`query` SHALL expose `GET /totals`, returning `200` with `items`: one item per `currency` and posting `type` found on the selected entries, with the sums of their `debits` and `credits` and `postingCount`, the number of distinct postings they belong to. Amounts SHALL be minor units, 0 when there are none, and SHALL never be added across currencies.

#### Scenario: Interchange by type
- **GIVEN** two `CARD_CLEARING` postings credit `int_INTERCHANGE_INCOME` 11 EUR and 10 EUR, and one `CARD_REFUND` posting debits it 10 EUR
- **WHEN** a client calls `GET /totals?accountId=int_INTERCHANGE_INCOME`
- **THEN** `items` holds EUR `CARD_CLEARING` with `postingCount` 2, debits 0 and credits 21
- **AND** EUR `CARD_REFUND` with `postingCount` 1, debits 10 and credits 0

#### Scenario: Currencies kept apart
- **GIVEN** `CARD_CLEARING` postings credit an account 11 EUR and 20 USD
- **WHEN** a client reads its totals
- **THEN** EUR and USD are separate items with credits 11 and 20

#### Scenario: Several entries of one posting
- **GIVEN** one posting credits an account 100 EUR and debits it 30 EUR
- **WHEN** a client reads its totals
- **THEN** the item has `postingCount` 1, debits 30 and credits 100

#### Scenario: No postings
- **WHEN** no posting touched the selected accounts in the period
- **THEN** the response is `200` with empty `items`

### Requirement: Account selection
A request SHALL select entries by exactly one of `accountId`, any well-formed customer or internal account id, or `accountType`, `CUSTOMER` or `INTERNAL`, which selects the entries of every account of that type. Entries in both buckets of a customer account SHALL be included.

#### Scenario: Only the account's own entries are summed
- **GIVEN** a `CARD_CLEARING` posting debits `cus_A` 5730 EUR, credits `int_SETTLEMENT_VISA` 5719 EUR and credits `int_INTERCHANGE_INCOME` 11 EUR
- **WHEN** a client reads the totals of `int_INTERCHANGE_INCOME`
- **THEN** the item has debits 0 and credits 11

#### Scenario: All customer accounts
- **GIVEN** `CARD_CLEARING` postings debit `cus_A` 5730 EUR and `cus_B` 5000 EUR, and a `TOP_UP` posting credits `cus_A` 10000 EUR
- **WHEN** a client calls `GET /totals?accountType=CUSTOMER`
- **THEN** `items` holds EUR `CARD_CLEARING` with `postingCount` 2 and debits 10730, and EUR `TOP_UP` with `postingCount` 1 and credits 10000

#### Scenario: One customer account
- **GIVEN** a `CARD_AUTHORIZATION` posting debits `cus_A` `AVAILABLE` and credits `cus_A` `HELD` 5730 EUR, and a `CARD_CLEARING` posting debits `cus_A` `HELD` 5730 EUR and credits `cus_A` `AVAILABLE` 730 EUR
- **WHEN** a client reads the totals of `cus_A`
- **THEN** the `CARD_AUTHORIZATION` item has debits 5730 and credits 5730, and the `CARD_CLEARING` item has debits 5730 and credits 730

#### Scenario: Posting between two accounts of the type counted once
- **GIVEN** one posting debits `cus_A` 1000 EUR and credits `cus_B` 1000 EUR
- **WHEN** a client reads the totals of `accountType` `CUSTOMER`
- **THEN** the item has `postingCount` 1, debits 1000 and credits 1000

### Requirement: Totals period
Optional `occurredFrom` (inclusive) and `occurredTo` (exclusive) query parameters, RFC 3339 timestamps, SHALL restrict the totals to postings whose `occurredAt` lies in that range. Either bound MAY be given alone; without bounds every posting is counted.

#### Scenario: One month
- **GIVEN** postings on an account occurred at 2026-10-31T23:59:59Z, 2026-11-01T00:00:00Z, 2026-11-30T23:59:59Z and 2026-12-01T00:00:00Z
- **WHEN** a client reads its totals with `occurredFrom=2026-11-01T00:00:00Z` and `occurredTo=2026-12-01T00:00:00Z`
- **THEN** exactly the two November postings are counted

#### Scenario: Late posting counts in the period it occurred
- **GIVEN** the November totals were read, and a posting with `occurredAt` in November is recorded in December
- **WHEN** the November totals are read after it is ingested
- **THEN** they include it

### Requirement: Totals order
Items SHALL be ordered by `currency`, then by `type`, both ascending.

#### Scenario: Stable order
- **GIVEN** an account has EUR postings of type `CARD_REFUND` and `CARD_CLEARING`, and USD postings of type `CARD_CLEARING`
- **WHEN** a client reads its totals
- **THEN** the items are EUR `CARD_CLEARING`, EUR `CARD_REFUND`, USD `CARD_CLEARING`

### Requirement: Totals agree with ingested postings
The totals of an account SHALL include every posting that transaction search returns for the same account and period, each counted once however often its event is delivered. This SHALL include postings ingested before totals existed. No read-your-writes guarantee is given for a posting just recorded in the journal.

#### Scenario: Redelivered posting counted once
- **WHEN** the event of a posting crediting an account 11 EUR is consumed twice
- **THEN** its item has `postingCount` 1 and credits 11

#### Scenario: Postings ingested before totals existed
- **GIVEN** `query` ingested postings before it offered totals
- **WHEN** it is upgraded and a client reads the totals
- **THEN** those postings are counted, with the same result as if they had been ingested after the upgrade

### Requirement: Invalid totals parameters rejected
An invalid request SHALL be rejected with `400` as an RFC 9457 problem with code `INVALID_PARAMETER` and `parameter` naming the offending input: a malformed `accountId`, an unknown `accountType`, a timestamp that is not RFC 3339, or `occurredTo` when `occurredFrom` is not before it. With neither `accountId` nor `accountType` it SHALL name `accountId`; with both, `accountType`.

#### Scenario: No selection
- **WHEN** a client calls `GET /totals` without `accountId` and `accountType`
- **THEN** the response is `400` with code `INVALID_PARAMETER` and `parameter` `accountId`

#### Scenario: Two selections
- **WHEN** a client sends both `accountId=int_INTERCHANGE_INCOME` and `accountType=INTERNAL`
- **THEN** the response is `400` with code `INVALID_PARAMETER` and `parameter` `accountType`

#### Scenario: Malformed account id
- **WHEN** `accountId` is `int_settlement`
- **THEN** the response is `400` with code `INVALID_PARAMETER` and `parameter` `accountId`

#### Scenario: Unknown account type
- **WHEN** `accountType` is `customer`
- **THEN** the response is `400` with code `INVALID_PARAMETER` and `parameter` `accountType`

#### Scenario: Empty period
- **WHEN** `occurredFrom` equals `occurredTo`
- **THEN** the response is `400` with code `INVALID_PARAMETER` and `parameter` `occurredTo`

#### Scenario: Malformed timestamp
- **WHEN** `occurredFrom` is `2026-11`
- **THEN** the response is `400` with code `INVALID_PARAMETER` and `parameter` `occurredFrom`
