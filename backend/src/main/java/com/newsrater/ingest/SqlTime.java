package com.newsrater.ingest;

import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.SqlParameterValue;

final class SqlTime {

    private SqlTime() {
    }

    static SqlParameterValue ts(Instant instant) {
        OffsetDateTime value = instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
        return new SqlParameterValue(Types.TIMESTAMP_WITH_TIMEZONE, value);
    }
}
