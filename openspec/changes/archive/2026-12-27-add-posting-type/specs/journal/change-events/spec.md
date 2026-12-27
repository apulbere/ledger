# Spec Delta

## MODIFIED Requirements

### Requirement: One event per recorded posting
For every recorded posting, the journal SHALL publish one event to topic `ledger.journal.transaction`, keyed by the posting `id`. The event SHALL carry the recorded posting: `id`, `idempotency_key`, `reference_id`, `occurred_at`, `posted_at`, `description`, `metadata`, `entries`, `versions` and `type`. `type` SHALL be null only for a posting recorded before `type` was required.

#### Scenario: Recorded posting is published
- **WHEN** a posting `T1` with `type` `CARD_CLEARING` debiting `cus_A` `AVAILABLE` 5000 EUR and crediting `int_SETTLEMENT_VISA` 5000 EUR is recorded
- **THEN** exactly one event with key `T1` appears on `ledger.journal.transaction`
- **AND** its `type` is `CARD_CLEARING`, its `entries` hold both entries with `line` and `accountType`, and its `versions` hold `cus_A` EUR with the version the posting returned

#### Scenario: Rejected posting publishes nothing
- **WHEN** a posting is rejected (validation error or reused `Idempotency-Key`)
- **THEN** no event for it appears on either topic

#### Scenario: Posting recorded without a type
- **GIVEN** posting `T0` was recorded before `type` was required
- **WHEN** its event is published or read again
- **THEN** the event is valid and its `type` is null
