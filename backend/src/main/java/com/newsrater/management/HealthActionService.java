package com.newsrater.management;

import com.newsrater.cluster.ClusterPipeline;
import com.newsrater.config.FeatureFlags;
import com.newsrater.dto.ManagementHealthActionResultDto;
import com.newsrater.dto.ManagementHealthConfirmRequest;
import com.newsrater.dto.ManagementHealthDto;
import com.newsrater.dto.ManagementHealthRetryRequest;
import com.newsrater.dto.ManagementIncidentDto;
import com.newsrater.dto.ManagementIncidentUpdateRequest;
import com.newsrater.ingest.IngestPipeline;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Administrator actions on System health. A retry uses the existing collection lease or the grouping
 * lock, so a second run does not overlap the one already in progress. Article identity stays with
 * the ingest dedupe, so a retry does not insert a second copy of an article.
 */
@Service
public class HealthActionService {

    private static final Logger log = LoggerFactory.getLogger(HealthActionService.class);

    private static final Set<String> INCIDENT_STATUSES = Set.of("INVESTIGATING", "IDENTIFIED", "MONITORING");

    private final ManagementHealthService health;

    private final HealthIncidentService incidents;

    private final IngestPipeline ingest;

    private final ClusterPipeline pipeline;

    private final FeatureFlags flags;

    private final ChangeLog changes;

    private final JdbcTemplate jdbc;

    public HealthActionService(
            ManagementHealthService health,
            HealthIncidentService incidents,
            IngestPipeline ingest,
            ClusterPipeline pipeline,
            FeatureFlags flags,
            ChangeLog changes,
            JdbcTemplate jdbc) {
        this.health = health;
        this.incidents = incidents;
        this.ingest = ingest;
        this.pipeline = pipeline;
        this.flags = flags;
        this.changes = changes;
        this.jdbc = jdbc;
    }

    public ManagementHealthDto check(String actor, ManagementHealthConfirmRequest request) {
        confirm(request == null ? null : request.confirm(), "CHECK");
        changes.insert(new ChangeLog.Entry(actor, "HEALTH_CHECK", null, null, "Ran a health check.",
                List.of(), List.of(), List.of(), false, "HEALTH", Map.of(), null));
        log.info("health.check actor={}", actor);
        return health.health();
    }

    public ManagementHealthActionResultDto retry(String code, ManagementHealthRetryRequest request, String actor) {
        confirm(request == null ? null : request.confirm(), "RETRY");
        String service = code == null ? "" : code.trim().toUpperCase();
        if ("GROUPING".equals(service)) {
            return retryGrouping(actor);
        }
        if ("COLLECTION".equals(service)) {
            return retryCollection(request == null ? null : request.jobId(), actor);
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This step cannot be retried from here.");
    }

    public ManagementIncidentDto incident(long id, ManagementIncidentUpdateRequest request, String actor) {
        confirm(request == null ? null : request.confirm(), "UPDATE");
        String status = request == null ? null : request.status();
        if ("RESOLVED".equals(status)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "An incident closes when the service recovers.");
        }
        if (status == null || !INCIDENT_STATUSES.contains(status)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a status for this incident.");
        }
        try {
            incidents.updateStatus(id, status, actor);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "That incident is not open.");
        }
        changes.insert(new ChangeLog.Entry(actor, "INCIDENT_STATUS", null, status,
                "Updated an incident status. This does not resolve it.",
                List.of(), List.of(), List.of(), false, "HEALTH", Map.of("incident", Long.toString(id)), null));
        log.info("health.incident actor={} id={} status={}", actor, id, status);
        return health.health().incidents().stream()
                .filter(incident -> incident.id() != null && incident.id() == id)
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That incident is not open."));
    }

    private ManagementHealthActionResultDto retryGrouping(String actor) {
        if (!flags.isCluster()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Article grouping is paused.");
        }
        if (pipeline.running()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Article grouping is already running.");
        }
        changes.insert(new ChangeLog.Entry(actor, "HEALTH_RETRY", null, "GROUPING", "Ran the grouping pass again.",
                List.of(), List.of(), List.of(), false, "HEALTH", Map.of(), null));
        log.info("health.retry actor={} service=GROUPING", actor);
        try {
            pipeline.run();
        } catch (RuntimeException ex) {
            log.warn("health.retry.fail service=GROUPING code={}", com.newsrater.cluster.JobRecorder.code(ex));
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The grouping pass did not complete.");
        }
        return new ManagementHealthActionResultDto("DONE", "The grouping pass finished.", null);
    }

    private ManagementHealthActionResultDto retryCollection(String jobId, String actor) {
        if (jobId == null || jobId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a failed collection.");
        }
        long runKey;
        try {
            runKey = Long.parseLong(jobId.trim());
        } catch (NumberFormatException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a failed collection.");
        }
        List<String[]> runs = jdbc.query("""
                SELECT source_code, status FROM ingest.fact_ingestion_run WHERE run_key = ?
                """, (rs, row) -> new String[] {rs.getString("source_code"), rs.getString("status")}, runKey);
        if (runs.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "That collection was not found.");
        }
        if (!"FAILED".equals(runs.get(0)[1])) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "That collection did not fail.");
        }
        String source = runs.get(0)[0];
        if (leased(source)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A collection is already running for this source.");
        }
        Long before = jdbc.queryForObject(
                "SELECT COALESCE(MAX(run_key), 0) FROM ingest.fact_ingestion_run WHERE source_code = ?",
                Long.class, source);
        changes.insert(new ChangeLog.Entry(actor, "HEALTH_RETRY", null, source, "Ran a failed collection again.",
                List.of(), List.of(), List.of(), false, "HEALTH", Map.of("run", Long.toString(runKey)), null));
        log.info("health.retry actor={} service=COLLECTION job={}", actor, runKey);
        try {
            ingest.runOne(source);
        } catch (RuntimeException ex) {
            log.warn("health.retry.fail service=COLLECTION code={}", com.newsrater.cluster.JobRecorder.code(ex));
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The collection did not complete.");
        }
        Long after = jdbc.queryForObject(
                "SELECT COALESCE(MAX(run_key), 0) FROM ingest.fact_ingestion_run WHERE source_code = ?",
                Long.class, source);
        if (after == null || before != null && after <= before) {
            return new ManagementHealthActionResultDto("ALREADY_RUNNING",
                    "A collection is already running for this source.", null);
        }
        String status = jdbc.queryForObject(
                "SELECT status FROM ingest.fact_ingestion_run WHERE run_key = ?", String.class, after);
        String id = Long.toString(after);
        if ("FAILED".equals(status)) {
            return new ManagementHealthActionResultDto("DONE",
                    "The collection ran and failed again. The reason is on this service.", id);
        }
        return new ManagementHealthActionResultDto("DONE", "The collection finished.", id);
    }

    private boolean leased(String source) {
        List<Instant> until = jdbc.query("""
                SELECT lease_until FROM ingest.ops_source_lease
                WHERE source_code = ? AND holder IS NOT NULL AND lease_until IS NOT NULL
                """, (rs, row) -> Rates.instant(rs, "lease_until"), source);
        return !until.isEmpty() && until.get(0) != null && until.get(0).isAfter(Instant.now());
    }

    private static void confirm(String given, String expected) {
        if (!expected.equals(given)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Confirm this action before it runs.");
        }
    }
}
