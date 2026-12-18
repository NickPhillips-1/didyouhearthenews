-- The code a failed collection run ended with, written in the same UPDATE that closes the run.
-- Runs closed before V15 keep a null code: the code was only logged then.

ALTER TABLE ingest.fact_ingestion_run ADD COLUMN failure_code VARCHAR(64);
