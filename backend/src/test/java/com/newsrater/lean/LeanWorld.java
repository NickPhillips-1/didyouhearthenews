package com.newsrater.lean;

import com.newsrater.ingest.ContentHash;
import com.newsrater.ingest.IngestTestBox;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Migrated in-memory H2. The live file at backend/data is not opened. */
final class LeanWorld {

    final JdbcTemplate jdbc;
    final String url;
    String lastError = "";

    static LeanWorld open() {
        DataSource dataSource = IngestTestBox.emptyDatabase();
        IngestTestBox.migrate(dataSource);
        return new LeanWorld(dataSource);
    }

    private LeanWorld(DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.url = ((DriverManagerDataSource) dataSource).getUrl();
    }

    int run(String... args) {
        List<String> command = new ArrayList<>();
        command.add(args[0]);
        command.add("--db");
        command.add(url);
        command.addAll(Arrays.asList(args).subList(1, args.length));
        LeanCli cli = new LeanCli();
        int code = cli.run(command.toArray(String[]::new));
        lastError = cli.lastError();
        return code;
    }

    void domain(String publisher, String domain) {
        jdbc.update("""
                INSERT INTO ingest.dim_publisher_domain (
                    publisher_code, domain, inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6), 'test', 'test', 1)
                """, publisher, domain);
    }

    void outlet(String domain, String name, String bias) {
        jdbc.update("""
                INSERT INTO dim_outlet (domain, name, bias) VALUES (?, ?, ?)
                """, domain, name, bias);
    }

    void article(String publisher, String domain, long key, String headline, String day, String source) {
        String url = "https://www." + domain + "/items/" + key;
        jdbc.update("""
                INSERT INTO ingest.dim_article (
                    article_key, publisher_code, canonical_url,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, ?, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6), 'test', 'test', 1)
                """, key, publisher, url);
        jdbc.update("""
                INSERT INTO ingest.fact_article (
                    article_key, publisher_code, headline, published_at, published_date_key,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, ?, ?, ?, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6), 'test', 'test', 1)
                """, key, publisher, headline, published(day), dateKey(day));
        bridge(domain, key, headline, source);
    }

    void bridge(String domain, long key, String headline, String source) {
        String url = "https://www." + domain + "/items/" + key;
        jdbc.update("""
                INSERT INTO ingest.bridge_article_source (
                    source_code, dedup_key, article_key, headline_hash, last_seen,
                    inserted_at, updated_at, inserted_by, updated_by, record_version)
                VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP(6),
                        CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6), 'test', 'test', 1)
                """, source, url + "#" + source, key, ContentHash.sha256(headline));
    }

    List<String> outlets() {
        return jdbc.query("""
                SELECT domain || '|' || name || '|' || CAST(bias AS VARCHAR)
                FROM dim_outlet ORDER BY domain
                """, (rs, row) -> rs.getString(1));
    }

    private static OffsetDateTime published(String day) {
        return OffsetDateTime.of(LocalDate.parse(day), LocalTime.NOON, ZoneOffset.UTC);
    }

    private static int dateKey(String day) {
        LocalDate date = LocalDate.parse(day);
        return date.getYear() * 10_000 + date.getMonthValue() * 100 + date.getDayOfMonth();
    }
}
