-- SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
CREATE TABLE ingestion_batches (
  id uuid PRIMARY KEY,
  match bigint NOT NULL,
  competition integer NOT NULL,
  season integer NOT NULL,
  commit text NOT NULL,
  state text NOT NULL CHECK (state IN ('PENDING', 'INGESTED', 'REJECTED', 'FAILED')),
  attempts integer NOT NULL DEFAULT 0 CHECK (attempts >= 0),
  reason text,
  next_attempt_at timestamptz,
  UNIQUE (match, commit)
);

CREATE INDEX ingestion_batches_edition_state ON ingestion_batches (competition, season, state);
