--liquibase formatted sql

--changeset ledger:create-table-transaction-entry
CREATE TABLE query.transaction_entry (
    transaction_id uuid        NOT NULL REFERENCES query.transaction (id),
    line           integer     NOT NULL,
    account_id     text        NOT NULL,
    account_type   text        NOT NULL,
    bucket         text,
    direction      text        NOT NULL,
    amount         bigint      NOT NULL,
    currency       char(3)     NOT NULL,
    occurred_at    timestamptz NOT NULL,
    type           text,
    PRIMARY KEY (transaction_id, line)
);
-- Postings already held: replaying their events would add nothing. Same derivation as ingestion.
INSERT INTO query.transaction_entry
    (transaction_id, line, account_id, account_type, bucket, direction, amount, currency, occurred_at, type)
SELECT t.id, (e->>'line')::integer, e->>'accountId', e->>'accountType', e->>'bucket', e->>'direction',
       (e->>'amount')::bigint, e->>'currency', t.occurred_at, t.type
FROM query.transaction t, jsonb_array_elements(t.entries) e;
CREATE INDEX transaction_entry_account_idx ON query.transaction_entry (account_id, occurred_at);
CREATE INDEX transaction_entry_account_type_idx ON query.transaction_entry (account_type, occurred_at);
--rollback DROP TABLE query.transaction_entry;
