CREATE TABLE imports (
  id uuid PRIMARY KEY,
  kind text NOT NULL CHECK (kind IN ('orders','refunds','payouts')),
  digest char(64) NOT NULL,
  filename text NOT NULL,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  UNIQUE(kind,digest)
);
CREATE TABLE source_records (
  kind text NOT NULL CHECK (kind IN ('orders','refunds','payouts')),
  record_id text NOT NULL,
  order_id text NOT NULL,
  payload jsonb NOT NULL,
  import_id uuid NOT NULL REFERENCES imports(id),
  source_row integer NOT NULL CHECK (source_row >= 2),
  PRIMARY KEY(kind,record_id)
);
CREATE INDEX source_order_idx ON source_records(order_id);
CREATE TABLE import_rows (
  import_id uuid NOT NULL REFERENCES imports(id),
  source_row integer NOT NULL,
  kind text NOT NULL,
  record_id text NOT NULL,
  PRIMARY KEY(import_id,source_row),
  FOREIGN KEY(kind,record_id) REFERENCES source_records(kind,record_id)
);
CREATE TABLE reconciliation_runs (
  sequence bigserial PRIMARY KEY,
  id uuid NOT NULL UNIQUE,
  as_of date NOT NULL,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  result jsonb NOT NULL
);
CREATE FUNCTION forbid_history_mutation() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Ledger history is immutable'; END;
$$;
CREATE TRIGGER immutable_runs BEFORE UPDATE OR DELETE ON reconciliation_runs
FOR EACH ROW EXECUTE FUNCTION forbid_history_mutation();
CREATE TRIGGER immutable_sources BEFORE UPDATE OR DELETE ON source_records
FOR EACH ROW EXECUTE FUNCTION forbid_history_mutation();
CREATE TRIGGER immutable_imports BEFORE UPDATE OR DELETE ON imports
FOR EACH ROW EXECUTE FUNCTION forbid_history_mutation();
CREATE TRIGGER immutable_import_rows BEFORE UPDATE OR DELETE ON import_rows
FOR EACH ROW EXECUTE FUNCTION forbid_history_mutation();
