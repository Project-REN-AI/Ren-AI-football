-- SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
CREATE TABLE outbox (
  position bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  batch_id uuid NOT NULL REFERENCES ingestion_batches (id),
  event jsonb NOT NULL,
  trace_context jsonb NOT NULL,
  published_at timestamptz
);

CREATE INDEX outbox_pending ON outbox (position) WHERE published_at IS NULL;
