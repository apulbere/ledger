--liquibase formatted sql

-- The log is append-only, so postings recorded before this keep a null type. NOT VALID skips them and
-- still checks every new row; a NOT NULL constraint would tell Debezium the column is never null.
--changeset ledger:add-transaction-type
ALTER TABLE journal.transaction ADD COLUMN type text;
ALTER TABLE journal.transaction
    ADD CONSTRAINT transaction_type_required CHECK (type IS NOT NULL) NOT VALID;
--rollback ALTER TABLE journal.transaction DROP COLUMN type;
