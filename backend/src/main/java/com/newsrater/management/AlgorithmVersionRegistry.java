package com.newsrater.management;

import com.newsrater.cluster.AlgorithmVersion;
import com.newsrater.cluster.JobRecorder;
import com.newsrater.dto.ManagementVersionMarkerDto;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The record of which grouping algorithm ran when. One row per version in
 * {@code cluster.dim_algorithm_version}: engine version, embedder, thresholds, a hash over the
 * thresholds and the checked-in word lists, and the first and last time a process started with it.
 *
 * <p>History starts at the first startup after V13. Nothing earlier is reconstructed: decisions made
 * before that keep a null version and are reported as "before measurements started", never assigned
 * to a made-up version.
 *
 * <p>Writing the row runs in its own transaction at startup and swallows its own failure, so a
 * registry problem cannot stop collecting, grouping, or publishing.
 */
@Component
public class AlgorithmVersionRegistry {

    private static final Logger log = LoggerFactory.getLogger(AlgorithmVersionRegistry.class);

    private final JdbcTemplate jdbc;
    private final AlgorithmVersion version;
    private final JobRecorder jobs;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transactions;

    public AlgorithmVersionRegistry(
            JdbcTemplate jdbc,
            AlgorithmVersion version,
            JobRecorder jobs,
            ApplicationEventPublisher events,
            PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.version = version;
        this.jobs = jobs;
        this.events = events;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** One recorded version. {@code thresholds} is decoded from the stored {@code name=value} list. */
    public record Row(
            String versionId,
            String engineVersion,
            String embedderVersion,
            String configHash,
            Map<String, String> thresholds,
            String lexiconHash,
            Instant firstSeenAt,
            Instant lastSeenAt,
            boolean backfilled) {
    }

    /** Decisions and timings recorded under one version. */
    record Activity(long decisions, Long averageDecisionMs, Long averagePassMs) {
    }

    @EventListener(ApplicationReadyEvent.class)
    @Order(5)
    public void register() {
        Instant started = Instant.now();
        try {
            boolean created = transactions.execute(tx -> upsert(Instant.now()));
            jobs.succeeded(JobRecorder.VERSION_REGISTRY, started, 1);
            if (Boolean.TRUE.equals(created)) {
                log.info("algorithm.version.new id={}", version.id());
                events.publishEvent(new ManagementChanged(
                        "ALGORITHM_CHANGED", "ALGORITHM", null, null, null));
            }
        } catch (RuntimeException ex) {
            log.warn("monitor.job.fail job=VERSION_REGISTRY code={}", JobRecorder.code(ex));
            jobs.failed(JobRecorder.VERSION_REGISTRY, started, ex);
        }
    }

    /** True when this startup recorded a version that was never seen before. */
    boolean upsert(Instant now) {
        int updated = jdbc.update("""
                UPDATE cluster.dim_algorithm_version SET last_seen_at = ? WHERE version_id = ?
                """, Rates.ts(now), version.id());
        if (updated > 0) {
            return false;
        }
        jdbc.update("""
                INSERT INTO cluster.dim_algorithm_version (
                    version_id, engine_version, embedder_version, config_hash, thresholds, lexicon_hash,
                    first_seen_at, last_seen_at, backfilled, note)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, FALSE, NULL)
                """,
                version.id(),
                version.engineVersion(),
                version.embedderVersion(),
                version.configHash(),
                version.encodedThresholds(),
                version.lexiconHash(),
                Rates.ts(now),
                Rates.ts(now));
        return true;
    }

    public String currentId() {
        return version.id();
    }

    /** Recorded versions, newest first by when they were first seen. */
    public List<Row> history() {
        return jdbc.query("""
                SELECT version_id, engine_version, embedder_version, config_hash, thresholds, lexicon_hash,
                       first_seen_at, last_seen_at, backfilled
                FROM cluster.dim_algorithm_version
                ORDER BY first_seen_at DESC, version_key DESC
                """, (rs, row) -> new Row(
                rs.getString("version_id"),
                rs.getString("engine_version"),
                rs.getString("embedder_version"),
                rs.getString("config_hash"),
                AlgorithmVersion.decode(rs.getString("thresholds")),
                rs.getString("lexicon_hash"),
                Rates.instant(rs, "first_seen_at"),
                Rates.instant(rs, "last_seen_at"),
                rs.getBoolean("backfilled")));
    }

    public Row find(String versionId) {
        for (Row row : history()) {
            if (row.versionId().equals(versionId)) {
                return row;
            }
        }
        return null;
    }

    /** Deployment markers for charts: when each version first ran, inside the chart's range. */
    public List<ManagementVersionMarkerDto> markers(Instant from, Instant to) {
        return jdbc.query("""
                SELECT version_id, first_seen_at
                FROM cluster.dim_algorithm_version
                WHERE first_seen_at >= ? AND first_seen_at < ?
                ORDER BY first_seen_at
                """, (rs, row) -> new ManagementVersionMarkerDto(
                rs.getString("version_id"), Rates.iso(Rates.instant(rs, "first_seen_at"))),
                Rates.ts(from), Rates.ts(to));
    }

    /** The version that first ran inside a window, when exactly one did. Used as an alert factor. */
    public String versionChangedIn(Instant from, Instant to) {
        List<ManagementVersionMarkerDto> markers = markers(from, to);
        return markers.isEmpty() ? null : markers.get(markers.size() - 1).versionId();
    }

    /** Decisions stamped with each version, their mean decision time, and the mean pass time. */
    Map<String, Activity> activity() {
        Map<String, long[]> decisions = new HashMap<>();
        jdbc.query("""
                SELECT algorithm_version AS id, COUNT(*) AS decisions,
                       SUM(CASE WHEN elapsed_ms IS NULL THEN 0 ELSE elapsed_ms END) AS elapsed,
                       SUM(CASE WHEN elapsed_ms IS NULL THEN 0 ELSE 1 END) AS timed
                FROM cluster.fact_trace
                WHERE rank_no = 0 AND algorithm_version IS NOT NULL
                GROUP BY algorithm_version
                """, rs -> {
            decisions.put(rs.getString("id"),
                    new long[] {rs.getLong("decisions"), rs.getLong("elapsed"), rs.getLong("timed")});
        });
        Map<String, long[]> passes = new HashMap<>();
        jdbc.query("""
                SELECT algorithm_version AS id, SUM(elapsed_ms) AS elapsed, COUNT(*) AS runs
                FROM cluster.fact_run
                WHERE algorithm_version IS NOT NULL AND elapsed_ms IS NOT NULL
                GROUP BY algorithm_version
                """, rs -> {
            passes.put(rs.getString("id"), new long[] {rs.getLong("elapsed"), rs.getLong("runs")});
        });
        Map<String, Activity> all = new HashMap<>();
        List<String> ids = new ArrayList<>(decisions.keySet());
        for (String id : passes.keySet()) {
            if (!decisions.containsKey(id)) {
                ids.add(id);
            }
        }
        for (String id : ids) {
            long[] decided = decisions.getOrDefault(id, new long[] {0, 0, 0});
            long[] passed = passes.getOrDefault(id, new long[] {0, 0});
            all.put(id, new Activity(
                    decided[0],
                    decided[2] > 0 ? Math.round(decided[1] / (double) decided[2]) : null,
                    passed[1] > 0 ? Math.round(passed[0] / (double) passed[1]) : null));
        }
        return all;
    }

    /** Threshold names whose value differs between two versions, in a stable order. */
    static List<String> changedThresholds(Map<String, String> newer, Map<String, String> older) {
        if (older == null || older.isEmpty()) {
            return List.of();
        }
        List<String> changed = new ArrayList<>();
        for (Map.Entry<String, String> entry : newer.entrySet()) {
            String before = older.get(entry.getKey());
            if (before == null || !before.equals(entry.getValue())) {
                changed.add(entry.getKey());
            }
        }
        for (String name : older.keySet()) {
            if (!newer.containsKey(name)) {
                changed.add(name);
            }
        }
        return List.copyOf(changed);
    }
}
