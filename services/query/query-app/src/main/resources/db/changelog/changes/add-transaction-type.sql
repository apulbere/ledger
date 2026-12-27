--liquibase formatted sql

-- Nullable: postings recorded before the journal required a type have none.
--changeset ledger:add-transaction-type
ALTER TABLE query.transaction ADD COLUMN type text;
--rollback ALTER TABLE query.transaction DROP COLUMN type;
