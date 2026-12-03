-- Preserve the exact CSV fields for provenance while storing financial values
-- as BIGINT paise. Generated columns cannot drift from the immutable source.
ALTER TABLE source_records
  ADD COLUMN gross_minor bigint GENERATED ALWAYS AS ((payload->>'gross_minor')::bigint) STORED,
  ADD COLUMN expected_fee_minor bigint GENERATED ALWAYS AS ((payload->>'expected_fee_minor')::bigint) STORED,
  ADD COLUMN refund_minor bigint GENERATED ALWAYS AS ((payload->>'refund_minor')::bigint) STORED,
  ADD COLUMN reported_refund_minor bigint GENERATED ALWAYS AS ((payload->>'reported_refund_minor')::bigint) STORED,
  ADD COLUMN net_minor bigint GENERATED ALWAYS AS ((payload->>'net_minor')::bigint) STORED,
  ADD CONSTRAINT valid_money CHECK (
    CASE kind
      WHEN 'orders' THEN gross_minor IS NOT NULL AND expected_fee_minor IS NOT NULL
        AND gross_minor BETWEEN 0 AND 10000000000 AND expected_fee_minor BETWEEN 0 AND 10000000000
      WHEN 'refunds' THEN refund_minor IS NOT NULL AND refund_minor BETWEEN 0 AND 10000000000
      WHEN 'payouts' THEN reported_refund_minor IS NOT NULL AND net_minor IS NOT NULL
        AND reported_refund_minor BETWEEN 0 AND 10000000000 AND net_minor BETWEEN 0 AND 10000000000
      ELSE false
    END
  );
