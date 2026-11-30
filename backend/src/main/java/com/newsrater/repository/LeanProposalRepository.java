package com.newsrater.repository;

import com.newsrater.model.Bias;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Reads {@code lean.proposal}. The latest row for a domain is the greatest
 * window end, then the latest update. An abstaining latest row is omitted,
 * so it does not replace a catalog rating and does not enter the bar.
 * Nothing here writes {@code PUBLIC.dim_outlet}.
 */
@Repository
public class LeanProposalRepository implements ProposalLean {

    private final JdbcTemplate jdbc;

    public LeanProposalRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<String, Bias> latestNonAbstain() {
        List<Row> rows = jdbc.query("""
                SELECT s.domain, p.proposed_bias, p.abstain, s.window_end, p.updated_at, p.proposal_key
                FROM lean.proposal p
                JOIN lean.sample s ON s.sample_key = p.sample_key
                """, (rs, index) -> new Row(
                rs.getString(1),
                rs.getString(2),
                rs.getBoolean(3),
                date(rs, 4),
                offset(rs, 5),
                rs.getLong(6)));
        Map<String, Row> latest = new HashMap<>();
        for (Row row : rows) {
            if (row.domain == null || row.domain.isBlank()) {
                continue;
            }
            String key = row.domain.toLowerCase(Locale.ROOT);
            Row current = latest.get(key);
            if (current == null || row.newerThan(current)) {
                latest.put(key, row);
            }
        }
        Map<String, Bias> counted = new HashMap<>();
        for (Map.Entry<String, Row> entry : latest.entrySet()) {
            Row row = entry.getValue();
            if (row.abstain || row.proposedBias == null) {
                continue;
            }
            Bias bias;
            try {
                bias = Bias.valueOf(row.proposedBias);
            } catch (IllegalArgumentException ignored) {
                continue;
            }
            if (bias.side() == null) {
                continue;
            }
            counted.put(entry.getKey(), bias);
        }
        return Map.copyOf(counted);
    }

    private static LocalDate date(ResultSet rs, int index) throws SQLException {
        Object value = rs.getObject(index);
        if (value == null) {
            return null;
        }
        if (value instanceof LocalDate date) {
            return date;
        }
        if (value instanceof java.sql.Date date) {
            return date.toLocalDate();
        }
        throw new SQLException("unexpected date " + value.getClass().getName());
    }

    private static OffsetDateTime offset(ResultSet rs, int index) throws SQLException {
        Object value = rs.getObject(index);
        if (value == null) {
            return null;
        }
        if (value instanceof OffsetDateTime offset) {
            return offset;
        }
        if (value instanceof java.sql.Timestamp timestamp) {
            return timestamp.toInstant().atOffset(ZoneOffset.UTC);
        }
        if (value instanceof LocalDateTime local) {
            return local.atOffset(ZoneOffset.UTC);
        }
        throw new SQLException("unexpected timestamp " + value.getClass().getName());
    }

    private record Row(
            String domain,
            String proposedBias,
            boolean abstain,
            LocalDate windowEnd,
            OffsetDateTime updatedAt,
            long proposalKey) {

        private boolean newerThan(Row other) {
            int byWindow = compare(windowEnd, other.windowEnd);
            if (byWindow != 0) {
                return byWindow > 0;
            }
            int byUpdate = compare(updatedAt, other.updatedAt);
            if (byUpdate != 0) {
                return byUpdate > 0;
            }
            return proposalKey > other.proposalKey;
        }

        private static <T extends Comparable<T>> int compare(T left, T right) {
            if (left == null && right == null) {
                return 0;
            }
            if (left == null) {
                return -1;
            }
            if (right == null) {
                return 1;
            }
            return left.compareTo(right);
        }
    }
}
