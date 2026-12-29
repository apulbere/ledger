CREATE SCHEMA demo;

CREATE TABLE demo.event (
    topic    text   NOT NULL,
    "offset" bigint NOT NULL,
    key      text   NOT NULL,
    value    text   NOT NULL,
    PRIMARY KEY (topic, "offset")
);

CREATE TABLE demo.consumer_offset (
    topic       text   PRIMARY KEY,
    next_offset bigint NOT NULL
);
INSERT INTO demo.consumer_offset VALUES ('ledger.journal.transaction', 0), ('ledger.journal.balance', 0);

CREATE FUNCTION demo.capture() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    source text  := 'ledger.' || TG_TABLE_SCHEMA || '.' || TG_TABLE_NAME;
    state  jsonb := to_jsonb(NEW);
BEGIN
    INSERT INTO demo.event (topic, "offset", key, value)
    SELECT source,
           (SELECT coalesce(max(e."offset") + 1, 0) FROM demo.event e WHERE e.topic = source),
           json_object_agg(a.attname, state -> a.attname ORDER BY a.attnum) FILTER (WHERE a.attname = ANY (TG_ARGV)),
           json_object_agg(a.attname, CASE a.atttypid
               WHEN 'jsonb'::regtype THEN to_jsonb(state ->> a.attname)
               WHEN 'timestamptz'::regtype THEN to_jsonb(to_char(
                   (state ->> a.attname)::timestamptz AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'))
               ELSE state -> a.attname
           END ORDER BY a.attnum)
    FROM pg_attribute a
    WHERE a.attrelid = TG_RELID AND a.attnum > 0 AND NOT a.attisdropped;
    RETURN NULL;
END
$$;

CREATE TRIGGER demo_capture AFTER INSERT ON journal.transaction
    FOR EACH ROW EXECUTE FUNCTION demo.capture('id');
CREATE TRIGGER demo_capture AFTER INSERT OR UPDATE ON journal.balance
    FOR EACH ROW EXECUTE FUNCTION demo.capture('account_id', 'currency');
