package com.newsrater.management;

import com.newsrater.dto.ManagementRateDto;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.SqlParameterValue;

/** Division, intervals, and time formatting for Management. A missing denominator is null, never NaN. */
final class Rates {

    private Rates() {
    }

    static Double ratio(double numerator, double denominator) {
        if (denominator <= 0 || !Double.isFinite(numerator) || !Double.isFinite(denominator)) {
            return null;
        }
        return finite(numerator / denominator);
    }

    static ManagementRateDto rate(long numerator, long denominator) {
        return new ManagementRateDto(numerator, denominator, ratio(numerator, denominator));
    }

    static Double finite(Double value) {
        return value == null || !Double.isFinite(value) ? null : value;
    }

    /** 95% Wilson score interval on {@code successes / n}; null when n is 0. */
    static double[] wilson(long successes, long n) {
        if (n <= 0) {
            return null;
        }
        double z = 1.959963984540054;
        double p = (double) successes / n;
        double z2 = z * z;
        double denominator = 1 + z2 / n;
        double centre = p + z2 / (2.0 * n);
        double spread = z * Math.sqrt(p * (1 - p) / n + z2 / (4.0 * n * n));
        double low = Math.max(0, (centre - spread) / denominator);
        double high = Math.min(1, (centre + spread) / denominator);
        return new double[] {low, high};
    }

    static String iso(Instant instant) {
        return instant == null ? null : instant.toString();
    }

    static Instant instant(ResultSet rs, String column) throws SQLException {
        Object value = rs.getObject(column);
        if (value == null) {
            return null;
        }
        if (value instanceof OffsetDateTime offset) {
            return offset.toInstant();
        }
        if (value instanceof Timestamp timestamp) {
            return timestamp.toInstant();
        }
        if (value instanceof java.time.ZonedDateTime zoned) {
            return zoned.toInstant();
        }
        return null;
    }

    static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    static Double nullableDouble(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : finite(value);
    }

    static SqlParameterValue ts(Instant instant) {
        return new SqlParameterValue(Types.TIMESTAMP_WITH_TIMEZONE,
                instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC));
    }

    static SqlParameterValue bigint(Long value) {
        return new SqlParameterValue(Types.BIGINT, value);
    }
}
