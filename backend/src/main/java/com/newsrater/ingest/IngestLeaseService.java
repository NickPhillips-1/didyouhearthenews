package com.newsrater.ingest;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * One UPDATE acquires the lease. The same transaction copies the new generation
 * onto an existing checkpoint and closes an open run whose lease has expired.
 */
@Service
public class IngestLeaseService {

    private static final Logger log = LoggerFactory.getLogger(IngestLeaseService.class);

    private final JdbcTemplate jdbc;

    public IngestLeaseService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public Optional<LeaseTicket> acquire(String sourceCode, String holder, Duration leaseFor) {
        Instant now = Instant.now();
        Instant until = now.plus(leaseFor);
        int rows = jdbc.update("""
                UPDATE ingest.ops_source_lease
                SET holder = ?,
                    lease_until = ?,
                    lease_generation = lease_generation + 1,
                    updated_at = ?,
                    updated_by = 'ingest',
                    record_version = record_version + 1
                WHERE source_code = ?
                  AND (holder IS NULL OR lease_until IS NULL OR lease_until < ?)
                """,
                holder, SqlTime.ts(until), SqlTime.ts(now), sourceCode, SqlTime.ts(now));
        if (rows != 1) {
            return Optional.empty();
        }
        long generation = jdbc.queryForObject(
                "SELECT lease_generation FROM ingest.ops_source_lease WHERE source_code = ?",
                Long.class, sourceCode);
        closeAbandonedRuns(sourceCode, now);
        jdbc.update("""
                UPDATE ingest.ops_source_checkpoint
                SET fence_generation = (
                        SELECT lease_generation FROM ingest.ops_source_lease WHERE source_code = ?
                    ),
                    updated_at = ?,
                    updated_by = 'ingest',
                    record_version = record_version + 1
                WHERE source_code = ?
                """,
                sourceCode, SqlTime.ts(now), sourceCode);
        return Optional.of(new LeaseTicket(sourceCode, holder, generation));
    }

    @Transactional
    public void release(LeaseTicket ticket) {
        jdbc.update("""
                UPDATE ingest.ops_source_lease
                SET holder = NULL,
                    lease_until = NULL,
                    updated_at = ?,
                    updated_by = 'ingest',
                    record_version = record_version + 1
                WHERE source_code = ? AND holder = ? AND lease_generation = ?
                """,
                SqlTime.ts(Instant.now()), ticket.sourceCode(), ticket.holder(), ticket.generation());
    }

    private void closeAbandonedRuns(String sourceCode, Instant now) {
        List<Long> open = jdbc.queryForList("""
                SELECT run_key FROM ingest.fact_ingestion_run
                WHERE source_code = ? AND status = 'OPEN'
                """, Long.class, sourceCode);
        for (Long runKey : open) {
            int updated = count(runKey, "UPDATED");
            int unchanged = count(runKey, "UNCHANGED");
            int rejected = count(runKey, "REJECT");
            int rows = jdbc.update("""
                    UPDATE ingest.fact_ingestion_run
                    SET status = 'FAILED',
                        finished_at = ?,
                        updated_count = ?,
                        unchanged_count = ?,
                        reject_count = ?,
                        updated_at = ?,
                        updated_by = 'ingest',
                        record_version = record_version + 1
                    WHERE run_key = ? AND status = 'OPEN'
                    """,
                    SqlTime.ts(now), updated, unchanged, rejected, SqlTime.ts(now), runKey);
            if (rows == 1) {
                log.info("ingest.run run_key={} source_code={}", runKey, sourceCode);
            }
        }
    }

    private int count(long runKey, String outcome) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM ingest.fact_article_observation
                WHERE run_key = ? AND outcome = ?
                """, Integer.class, runKey, outcome);
        return count == null ? 0 : count;
    }
}
