--liquibase formatted sql

--changeset ledger:add-transaction-reference-index
-- Search by reference: order and keyset cursor in one index range scan.
CREATE INDEX transaction_reference_idx
    ON query.transaction (reference_id, occurred_at DESC, id DESC) WHERE reference_id IS NOT NULL;
--rollback DROP INDEX query.transaction_reference_idx;
