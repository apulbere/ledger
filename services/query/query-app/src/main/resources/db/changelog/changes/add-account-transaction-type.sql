--liquibase formatted sql

--changeset ledger:add-account-transaction-type
ALTER TABLE query.account_transaction ADD COLUMN type text;
-- Postings already held: replaying their events would add nothing.
UPDATE query.account_transaction a SET type = t.type
FROM query.transaction t WHERE t.id = a.transaction_id AND t.type IS NOT NULL;
-- A rare type on a busy account is still one index range scan.
CREATE INDEX account_transaction_type_search_idx
    ON query.account_transaction (account_id, type, occurred_at DESC, transaction_id DESC);
--rollback DROP INDEX query.account_transaction_type_search_idx;
--rollback ALTER TABLE query.account_transaction DROP COLUMN type;
