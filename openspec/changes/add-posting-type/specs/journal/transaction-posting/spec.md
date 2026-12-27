# Spec Delta

## ADDED Requirements

### Requirement: Posting type
Every posting SHALL carry a `type` naming the business event it records: 3 to 64 characters, an upper-case letter followed by upper-case letters, digits or `_`. A missing, null or badly formed `type` SHALL be rejected with `400` and code `MALFORMED_REQUEST`. The journal SHALL accept any well-formed `type` and SHALL NOT check that the entries fit it.

#### Scenario: Type is recorded and returned
- **WHEN** a valid posting with `type` `CARD_CLEARING` is recorded
- **THEN** the response is `201 Created` and its `type` is `CARD_CLEARING`

#### Scenario: Missing type rejected
- **WHEN** a posting omits `type` or sends `type` `null`
- **THEN** the response is `400` with code `MALFORMED_REQUEST`
- **AND** nothing is recorded

#### Scenario: Badly formed type rejected
- **WHEN** a posting has `type` `card_clearing`, `CARD CLEARING`, `AB`, an empty string, a 65-character name or the number 1
- **THEN** the response is `400` with code `MALFORMED_REQUEST`
- **AND** nothing is recorded

#### Scenario: New type accepted
- **WHEN** a valid posting has a well-formed `type` never used before, such as `ATM_WITHDRAWAL`
- **THEN** it is recorded with that `type`

#### Scenario: Entries are not checked against the type
- **WHEN** a balanced posting with `type` `TOP_UP` has the entries of a card clearing
- **THEN** it is recorded

#### Scenario: Clearing with interchange
- **WHEN** a `CARD_CLEARING` posting debits `cus_A` `HELD` 5730 EUR, credits `int_SETTLEMENT_VISA` 5719 EUR and credits `int_INTERCHANGE_INCOME` 11 EUR
- **THEN** it is recorded with those three entries

#### Scenario: Refund returning interchange
- **WHEN** a `CARD_REFUND` posting credits `cus_A` `AVAILABLE` 5730 EUR, debits `int_SETTLEMENT_VISA` 5719 EUR and debits `int_INTERCHANGE_INCOME` 11 EUR
- **THEN** it is recorded with those three entries

## MODIFIED Requirements

### Requirement: Record a posting
The journal SHALL expose `POST /transactions` accepting a JSON posting with a required `type`, optional `referenceId` (≤128 chars, not unique, links related postings), `occurredAt` (RFC 3339 timestamp), `description` (≤500 chars), `metadata` (JSON object), and a required `entries` array. On success it SHALL respond `201 Created` with the recorded posting.

#### Scenario: Valid posting is recorded
- **WHEN** a client posts two entries that debit and credit 5000 EUR minor units between two valid accounts with a well-formed `type` and a new `Idempotency-Key`
- **THEN** the response is `201 Created`
- **AND** the body contains a server-assigned `id`, a server-assigned `postedAt`, the submitted envelope fields, the entries and `versions`

#### Scenario: referenceId shared by related postings
- **WHEN** two postings are recorded with the same `referenceId`
- **THEN** both are recorded

#### Scenario: occurredAt defaults to postedAt
- **WHEN** a valid posting omits `occurredAt`
- **THEN** the recorded `occurredAt` equals its `postedAt`
