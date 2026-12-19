-- The integer percent columns stay the public remainder method.
-- Precise percents are calculated when the page is read and are not stored here.
ALTER TABLE cluster.fact_distribution
    ADD COLUMN method_version VARCHAR(32) DEFAULT 'public-remainder-v1' NOT NULL;
