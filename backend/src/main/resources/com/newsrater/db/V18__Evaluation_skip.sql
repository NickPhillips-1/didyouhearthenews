-- Skip is a stored answer on the daily accuracy check. It counts toward the day's
-- progress and stays out of precision and recall, the same way "I'm not sure" does.
-- Older answers are unchanged.

ALTER TABLE cluster.fact_evaluation_label DROP CONSTRAINT ck_evaluation_answer;

ALTER TABLE cluster.fact_evaluation_label ADD CONSTRAINT ck_evaluation_answer
    CHECK (answer IN ('SAME', 'DIFFERENT', 'NOT_SURE', 'SKIP'));
