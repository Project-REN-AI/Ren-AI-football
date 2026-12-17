-- SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
CREATE INDEX ingestion_batches_pending ON ingestion_batches (match, id) WHERE state = 'PENDING';
