package com.newsrater.cluster;

import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * One row per background task outcome in {@code cluster.fact_job_run}, in its own transaction.
 * Recording never throws: a broken record must not turn a working task into a failed one.
 */
@Component
public class JobRecorder {

    public static final String GROUPING = "GROUPING";
    public static final String MONITORING = "MONITORING";
    public static final String EVALUATION_SAMPLE = "EVALUATION_SAMPLE";
    public static final String BENCHMARK = "BENCHMARK";
    public static final String VERSION_REGISTRY = "VERSION_REGISTRY";

    private static final Logger log = LoggerFactory.getLogger(JobRecorder.class);

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    public JobRecorder(JdbcTemplate jdbc, PlatformTransactionManager transactions) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactions);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void succeeded(String job, Instant started, long items) {
        write(job, started, "SUCCEEDED", items, null);
    }

    public void failed(String job, Instant started, Throwable error) {
        write(job, started, "FAILED", null, code(error));
    }

    /** The exception class, then the class of its root cause when that differs. */
    public static String code(Throwable error) {
        if (error == null) {
            return null;
        }
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String outer = error.getClass().getSimpleName();
        String inner = root.getClass().getSimpleName();
        String code = outer.equals(inner) ? outer : outer + ":" + inner;
        return code.length() <= 128 ? code : code.substring(0, 128);
    }

    private void write(String job, Instant started, String status, Long items, String errorCode) {
        Instant finished = Instant.now();
        try {
            transactions.executeWithoutResult(tx -> jdbc.update("""
                    INSERT INTO cluster.fact_job_run (job, started_at, finished_at, status, items, error_code, elapsed_ms)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """,
                    job,
                    ts(started == null ? finished : started),
                    ts(finished),
                    status,
                    new SqlParameterValue(Types.BIGINT, items),
                    errorCode,
                    Math.max(0L, finished.toEpochMilli() - (started == null ? finished : started).toEpochMilli())));
        } catch (RuntimeException ex) {
            log.warn("job.record.fail job={} status={} code={}", job, status, ex.getClass().getSimpleName());
        }
    }

    private static SqlParameterValue ts(Instant instant) {
        return new SqlParameterValue(Types.TIMESTAMP_WITH_TIMEZONE, OffsetDateTime.ofInstant(instant, ZoneOffset.UTC));
    }
}
