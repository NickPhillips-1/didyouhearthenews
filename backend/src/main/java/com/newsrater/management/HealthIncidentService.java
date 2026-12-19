package com.newsrater.management;

import com.newsrater.dto.ManagementIncidentDto;
import com.newsrater.dto.ManagementProcessDto;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Operational incidents. The page reads them without writing. The monitoring job is what opens,
 * refreshes, and resolves them, with one log line when an alert opens and one when it clears.
 * Marking an incident identified does not resolve it.
 */
@Service
public class HealthIncidentService {

    private static final Logger log = LoggerFactory.getLogger(HealthIncidentService.class);

    private static final Duration RETAIN = Duration.ofDays(90);

    private static final Duration HISTORY = Duration.ofDays(14);

    private final JdbcTemplate jdbc;

    private final Duration cooldown;

    public HealthIncidentService(
            JdbcTemplate jdbc,
            @Value("${news-rater.health.alert-cooldown:PT15M}") Duration cooldown) {
        this.jdbc = jdbc;
        this.cooldown = cooldown == null || cooldown.isNegative() || cooldown.isZero()
                ? Duration.ofMinutes(15) : cooldown;
    }

    /** Open problems from the current check, overlaid on stored rows, plus recent resolved history. */
    public List<ManagementIncidentDto> present(List<ManagementProcessDto> processes, Instant now) {
        List<Draft> live = drafts(processes, now);
        Map<String, Row> open = new LinkedHashMap<>();
        for (Row row : loadOpen()) {
            open.put(row.fingerprint(), row);
        }
        List<ManagementIncidentDto> incidents = new ArrayList<>();
        for (Draft draft : live) {
            Row row = open.remove(draft.fingerprint());
            incidents.add(toDto(draft, row, now));
        }
        for (Row row : open.values()) {
            incidents.add(resolved(row, row.lastSeen()));
        }
        for (Row row : loadResolvedSince(now.minus(HISTORY))) {
            boolean shown = incidents.stream().anyMatch(incident -> incident.id() != null && incident.id() == row.id());
            if (!shown) {
                incidents.add(resolved(row, row.resolvedAt()));
            }
        }
        incidents.sort((left, right) -> {
            int openRank = (left.resolvedAt() == null ? 0 : 1) - (right.resolvedAt() == null ? 0 : 1);
            if (openRank != 0) {
                return openRank;
            }
            return right.startedAt().compareTo(left.startedAt());
        });
        return incidents;
    }

    /** Persist the current problems. Called from the monitoring job, not from a page read. */
    @Transactional
    public void sync(List<ManagementProcessDto> processes, Instant now) {
        syncDrafts(drafts(processes, now), now);
    }

    @Transactional
    public void updateStatus(long id, String status, String actor) {
        int updated = jdbc.update("""
                UPDATE cluster.fact_ops_incident
                SET status = ?, updated_by = ?, last_seen_at = last_seen_at
                WHERE incident_key = ? AND resolved_at IS NULL
                """, status, actor, id);
        if (updated == 0) {
            throw new IllegalArgumentException("missing");
        }
    }

    void syncDrafts(List<Draft> drafts, Instant now) {
        jdbc.update("""
                DELETE FROM cluster.fact_ops_incident
                WHERE resolved_at IS NOT NULL AND resolved_at < ?
                """, Rates.ts(now.minus(RETAIN)));
        Map<String, Row> open = new LinkedHashMap<>();
        for (Row row : loadOpen()) {
            open.put(row.fingerprint(), row);
        }
        for (Draft draft : drafts) {
            Row row = open.remove(draft.fingerprint());
            if (row == null) {
                Row cooled = latestResolved(draft.fingerprint());
                if (cooled != null && cooled.cooldownUntil() != null && cooled.cooldownUntil().isAfter(now)) {
                    jdbc.update("""
                            UPDATE cluster.fact_ops_incident
                            SET resolved_at = NULL, status = 'INVESTIGATING', last_seen_at = ?,
                                summary = ?, severity = ?, affected_jobs = ?
                            WHERE incident_key = ?
                            """, Rates.ts(now), cap(draft.summary()), draft.severity(),
                            Rates.bigint(draft.affected()), cooled.id());
                } else {
                    insert(draft, now);
                    log.info("monitor.ops.alert service={} severity={}", draft.service(), draft.severity());
                }
            } else {
                jdbc.update("""
                        UPDATE cluster.fact_ops_incident
                        SET last_seen_at = ?, summary = ?, severity = ?, affected_jobs = ?
                        WHERE incident_key = ?
                        """, Rates.ts(now), cap(draft.summary()), draft.severity(),
                        Rates.bigint(draft.affected()), row.id());
            }
        }
        for (Row row : open.values()) {
            jdbc.update("""
                    UPDATE cluster.fact_ops_incident
                    SET resolved_at = ?, last_seen_at = ?
                    WHERE incident_key = ? AND resolved_at IS NULL
                    """, Rates.ts(now), Rates.ts(now), row.id());
            log.info("monitor.ops.alert.cleared service={}", row.service());
        }
    }

    private void insert(Draft draft, Instant now) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var ps = connection.prepareStatement("""
                    INSERT INTO cluster.fact_ops_incident (
                        fingerprint, service_code, severity, status, summary, started_at, last_seen_at,
                        affected_jobs, cooldown_until)
                    VALUES (?, ?, ?, 'INVESTIGATING', ?, ?, ?, ?, ?)
                    """, new String[] {"incident_key"});
            ps.setString(1, draft.fingerprint());
            ps.setString(2, draft.service());
            ps.setString(3, draft.severity());
            ps.setString(4, cap(draft.summary()));
            ps.setObject(5, Rates.ts(draft.started()).getValue());
            ps.setObject(6, Rates.ts(now).getValue());
            if (draft.affected() == null) {
                ps.setNull(7, java.sql.Types.BIGINT);
            } else {
                ps.setLong(7, draft.affected());
            }
            ps.setObject(8, Rates.ts(now.plus(cooldown)).getValue());
            return ps;
        }, keys);
    }

    private List<Draft> drafts(List<ManagementProcessDto> processes, Instant now) {
        List<Draft> drafts = new ArrayList<>();
        if (processes == null) {
            return drafts;
        }
        for (ManagementProcessDto process : processes) {
            if (!"FAILED".equals(process.status()) && !"DELAYED".equals(process.status())) {
                continue;
            }
            Instant started = now;
            if (process.recentErrors() != null && !process.recentErrors().isEmpty()
                    && process.recentErrors().get(0).at() != null) {
                try {
                    started = Instant.parse(process.recentErrors().get(0).at());
                } catch (RuntimeException ignored) {
                    started = now;
                }
            }
            String severity = "FAILED".equals(process.status()) && process.critical() ? "CRITICAL" : "WARNING";
            String summary = process.reason() == null || process.reason().isBlank()
                    ? "This step needs attention." : process.reason();
            drafts.add(new Draft(process.code() + ":" + process.status(), process.code(), severity, summary,
                    started, process.failed()));
        }
        return drafts;
    }

    private ManagementIncidentDto toDto(Draft draft, Row row, Instant now) {
        if (row == null) {
            return new ManagementIncidentDto(null, draft.service(), draft.severity(), "INVESTIGATING",
                    Rates.iso(draft.started()), Rates.iso(now), null, draft.affected(), draft.summary(), false);
        }
        return new ManagementIncidentDto(row.id(), row.service(), row.severity(), row.status(),
                Rates.iso(row.started()), Rates.iso(row.lastSeen()), null, row.affected(), row.summary(), true);
    }

    private ManagementIncidentDto resolved(Row row, Instant when) {
        return new ManagementIncidentDto(row.id(), row.service(), row.severity(), "RESOLVED",
                Rates.iso(row.started()), Rates.iso(row.lastSeen()), Rates.iso(when), row.affected(),
                row.summary(), true);
    }

    private List<Row> loadOpen() {
        return jdbc.query("""
                SELECT incident_key, fingerprint, service_code, severity, status, summary, started_at,
                       last_seen_at, resolved_at, affected_jobs, cooldown_until
                FROM cluster.fact_ops_incident
                WHERE resolved_at IS NULL
                ORDER BY started_at DESC, incident_key DESC
                """, (rs, number) -> row(rs));
    }

    private List<Row> loadResolvedSince(Instant since) {
        return jdbc.query("""
                SELECT incident_key, fingerprint, service_code, severity, status, summary, started_at,
                       last_seen_at, resolved_at, affected_jobs, cooldown_until
                FROM cluster.fact_ops_incident
                WHERE resolved_at IS NOT NULL AND resolved_at >= ?
                ORDER BY resolved_at DESC, incident_key DESC
                FETCH FIRST 40 ROWS ONLY
                """, (rs, number) -> row(rs), Rates.ts(since));
    }

    private Row latestResolved(String fingerprint) {
        List<Row> rows = jdbc.query("""
                SELECT incident_key, fingerprint, service_code, severity, status, summary, started_at,
                       last_seen_at, resolved_at, affected_jobs, cooldown_until
                FROM cluster.fact_ops_incident
                WHERE fingerprint = ? AND resolved_at IS NOT NULL
                ORDER BY resolved_at DESC, incident_key DESC
                FETCH FIRST 1 ROW ONLY
                """, (rs, number) -> row(rs), fingerprint);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private static Row row(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Row(
                rs.getLong("incident_key"),
                rs.getString("fingerprint"),
                rs.getString("service_code"),
                rs.getString("severity"),
                rs.getString("status"),
                rs.getString("summary"),
                Rates.instant(rs, "started_at"),
                Rates.instant(rs, "last_seen_at"),
                Rates.instant(rs, "resolved_at"),
                Rates.nullableLong(rs, "affected_jobs"),
                Rates.instant(rs, "cooldown_until"));
    }

    private static String cap(String value) {
        if (value == null) {
            return "";
        }
        return value.length() <= 500 ? value : value.substring(0, 500);
    }

    record Draft(String fingerprint, String service, String severity, String summary, Instant started, Long affected) {
    }

    private record Row(
            long id,
            String fingerprint,
            String service,
            String severity,
            String status,
            String summary,
            Instant started,
            Instant lastSeen,
            Instant resolvedAt,
            Long affected,
            Instant cooldownUntil) {
    }
}
