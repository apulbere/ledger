# Spec Delta

## MODIFIED Requirements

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
