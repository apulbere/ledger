--liquibase formatted sql

--changeset ledger:create-table-account-movement
CREATE TABLE query.account_movement (
    account_id     text        NOT NULL,
    transaction_id uuid        NOT NULL REFERENCES query.transaction (id),
    currency       char(3)     NOT NULL,
    account_type   text        NOT NULL,
    occurred_at    timestamptz NOT NULL,
    type           text,
    debit          bigint      NOT NULL,
    credit         bigint      NOT NULL,
    PRIMARY KEY (account_id, transaction_id, currency)
);
-- Postings already held: replaying their events would add nothing. Same derivation as ingestion.
INSERT INTO query.account_movement
    (account_id, transaction_id, currency, account_type, occurred_at, type, debit, credit)
SELECT e->>'accountId', t.id, e->>'currency', e->>'accountType', t.occurred_at, t.type,
       coalesce(sum((e->>'amount')::bigint) FILTER (WHERE e->>'direction' = 'DEBIT'), 0),
       coalesce(sum((e->>'amount')::bigint) FILTER (WHERE e->>'direction' = 'CREDIT'), 0)
FROM query.transaction t, jsonb_array_elements(t.entries) e
GROUP BY t.id, e->>'accountId', e->>'currency', e->>'accountType';
CREATE INDEX account_movement_account_idx ON query.account_movement (account_id, occurred_at);
CREATE INDEX account_movement_account_type_idx ON query.account_movement (account_type, occurred_at);
--rollback DROP TABLE query.account_movement;
