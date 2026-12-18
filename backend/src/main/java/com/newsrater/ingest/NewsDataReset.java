package com.newsrater.ingest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Plain {@code main} that clears local briefings and the corpus.
 * It does not start Spring and it does not start the ingest scheduler.
 * Run it from {@code backend/} so the default file URL and {@code ./data/backups} resolve.
 */
public final class NewsDataReset {

    public static final String DEFAULT_JDBC_URL =
            "jdbc:h2:file:./data/newsrater;IFEXISTS=TRUE";

    public static final String CONFIRM = "RESET-NEWS-DATA";

    private static final Path DEFAULT_BACKUP_DIRECTORY = Path.of("data", "backups");

    private static final DateTimeFormatter STAMP = DateTimeFormatter
            .ofPattern("yyyyMMdd'T'HHmmssSSS'Z'")
            .withZone(ZoneOffset.UTC);

    private static final String[] COUNTED = {
            "cluster.fact_membership",
            "cluster.fact_briefing",
            "cluster.fact_audit",
            "cluster.fact_posting",
            "cluster.fact_feature",
            "cluster.fact_run",
            "cluster.fact_lesson",
            "cluster.dim_event",
            "public.fact_article",
            "public.dim_story",
            "ingest.dim_article",
            "ingest.fact_article",
            "ingest.bridge_article_source",
            "ingest.fact_article_observation",
            "ingest.fact_row_audit",
            "ingest.fact_ingestion_run",
            "ingest.raw_payload",
            "lean.sample",
            "lean.sample_article",
            "lean.review",
            "lean.adjudication",
            "lean.proposal"
    };

    /**
     * Lease and checkpoint rows stay. Their {@code run_key} is cleared first so
     * deleting {@code fact_ingestion_run} does not fail {@code fk_lease_run}.
     * Acquire only updates a lease that already exists.
     */
    private static final String[] DELETES = {
            "DELETE FROM cluster.fact_membership",
            "DELETE FROM cluster.fact_briefing",
            "DELETE FROM cluster.fact_audit",
            "DELETE FROM cluster.fact_posting",
            "DELETE FROM cluster.fact_feature",
            "DELETE FROM cluster.fact_run",
            "DELETE FROM cluster.fact_lesson",
            "DELETE FROM cluster.dim_event",
            "DELETE FROM PUBLIC.fact_article",
            "DELETE FROM PUBLIC.dim_story",
            "DELETE FROM ingest.fact_article_observation",
            "DELETE FROM ingest.fact_row_audit",
            "DELETE FROM ingest.bridge_article_source",
            "DELETE FROM ingest.fact_article",
            "DELETE FROM ingest.dim_article",
            "DELETE FROM ingest.raw_payload",
            "UPDATE ingest.ops_source_lease SET run_key = NULL, holder = NULL, lease_until = NULL",
            "UPDATE ingest.ops_source_checkpoint SET run_key = NULL, etag = NULL, last_modified = NULL, archive_url = NULL",
            "DELETE FROM ingest.fact_ingestion_run",
            "DELETE FROM lean.proposal",
            "DELETE FROM lean.adjudication",
            "DELETE FROM lean.review",
            "DELETE FROM lean.sample_article",
            "DELETE FROM lean.sample"
    };

    private String lastError = "";
    private String lastOutput = "";

    public static void main(String[] args) {
        System.exit(new NewsDataReset().run(args));
    }

    public String lastError() {
        return lastError;
    }

    public String lastOutput() {
        return lastOutput;
    }

    public int run(String[] args) {
        try {
            Command command = parse(args == null ? new String[0] : args);
            requireOperatorUrl(command.jdbcUrl());
            return complete(command, DEFAULT_BACKUP_DIRECTORY);
        } catch (ResetException ex) {
            return fail(ex.code, ex.getMessage());
        } catch (RuntimeException ex) {
            return fail(2, rootMessage(ex));
        }
    }

    /**
     * In-memory entry for tests. {@link #run(String[])} refuses any URL that is not
     * an H2 file URL with {@code IFEXISTS=TRUE} and without {@code AUTO_SERVER}.
     */
    int runInMemory(String jdbcUrl, Path backupDirectory, String... args) {
        try {
            requireMemoryUrl(jdbcUrl);
            String[] tokens = args == null ? new String[0] : args;
            for (String token : tokens) {
                if ("--db".equals(token)) {
                    throw new ResetException(1, "the test entry does not take --db");
                }
            }
            Command parsed = parse(tokens);
            return complete(new Command(jdbcUrl, parsed.execute(), parsed.confirm()), backupDirectory);
        } catch (ResetException ex) {
            return fail(ex.code, ex.getMessage());
        } catch (RuntimeException ex) {
            return fail(2, rootMessage(ex));
        }
    }

    private int complete(Command command, Path backupDirectory) {
        try {
            return perform(command, backupDirectory);
        } catch (ResetException ex) {
            return fail(ex.code, ex.getMessage());
        } catch (Exception ex) {
            return fail(2, rootMessage(ex));
        }
    }

    private int perform(Command command, Path backupDirectory) throws Exception {
        try (Connection conn = open(command.jdbcUrl())) {
            conn.setAutoCommit(true);
            String counts = report(conn, command.jdbcUrl());
            if (!command.execute()) {
                emit(counts + "mode=dry-run\n");
                return 0;
            }
            if (!CONFIRM.equals(command.confirm())) {
                emit(counts + "mode=dry-run\n");
                return fail(1, "--execute requires --confirm " + CONFIRM);
            }
            Path backup;
            try {
                backup = writeBackup(conn, backupDirectory);
            } catch (Exception ex) {
                emit(counts + "mode=dry-run\n");
                throw ex;
            }
            deleteNewsData(conn);
            emit(counts + "mode=execute\nbackup=" + display(backup) + "\n");
            return 0;
        }
    }

    private static Command parse(String[] args) {
        String jdbcUrl = DEFAULT_JDBC_URL;
        boolean execute = false;
        String confirm = null;
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            switch (arg) {
                case "--db" -> jdbcUrl = value(args, ++i, "--db");
                case "--execute" -> execute = true;
                case "--confirm" -> confirm = value(args, ++i, "--confirm");
                default -> throw new ResetException(1, "unexpected argument: " + arg + "\n" + usage());
            }
        }
        return new Command(jdbcUrl, execute, confirm);
    }

    private static String value(String[] args, int index, String flag) {
        if (index >= args.length || args[index].startsWith("--")) {
            throw new ResetException(1, "missing value for " + flag);
        }
        return args[index];
    }

    private static void requireOperatorUrl(String url) {
        if (url != null && hasAutoServer(url)) {
            throw new ResetException(1, "refusing JDBC URL that sets AUTO_SERVER");
        }
        if (url == null || !url.regionMatches(true, 0, "jdbc:h2:file:", 0, "jdbc:h2:file:".length())) {
            throw new ResetException(1, "refusing JDBC URL that is not jdbc:h2:file:");
        }
        if (!ifExistsTrue(url)) {
            throw new ResetException(1, "refusing JDBC URL without IFEXISTS=TRUE");
        }
    }

    private static void requireMemoryUrl(String url) {
        if (url != null && hasAutoServer(url)) {
            throw new ResetException(1, "refusing JDBC URL that sets AUTO_SERVER");
        }
        if (url == null || !url.regionMatches(true, 0, "jdbc:h2:mem:", 0, "jdbc:h2:mem:".length())) {
            throw new ResetException(1, "test entry accepts only jdbc:h2:mem:");
        }
    }

    private static boolean hasAutoServer(String url) {
        return url.toUpperCase(Locale.ROOT).replace(" ", "").contains("AUTO_SERVER");
    }

    private static boolean ifExistsTrue(String url) {
        int semi = url.indexOf(';');
        if (semi < 0 || semi + 1 >= url.length()) {
            return false;
        }
        for (String part : url.substring(semi + 1).split(";", -1)) {
            int eq = part.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = part.substring(0, eq).trim();
            String value = part.substring(eq + 1).trim();
            if (key.equalsIgnoreCase("IFEXISTS") && value.equalsIgnoreCase("TRUE")) {
                return true;
            }
        }
        return false;
    }

    private static String report(Connection conn, String url) throws SQLException {
        StringBuilder report = new StringBuilder();
        report.append("jdbc=").append(url).append('\n');
        for (String table : COUNTED) {
            report.append(table).append('=').append(count(conn, table)).append('\n');
        }
        return report.toString();
    }

    private static long count(Connection conn, String table) throws SQLException {
        try (Statement statement = conn.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
            if (!rs.next()) {
                throw new SQLException("count returned no row for " + table);
            }
            return rs.getLong(1);
        }
    }

    private static Path writeBackup(Connection conn, Path backupDirectory) throws IOException, SQLException {
        if (backupDirectory == null) {
            throw new ResetException(2, "backup directory is required");
        }
        Path directory = backupDirectory.toAbsolutePath().normalize();
        Files.createDirectories(directory);
        String stamp = STAMP.format(Instant.now());
        Path file = directory.resolve("newsrater-" + stamp + ".sql");
        if (Files.exists(file)) {
            file = directory.resolve("newsrater-" + stamp + "-" + System.nanoTime() + ".sql");
        }
        String literal = file.toString().replace("'", "''");
        try (Statement statement = conn.createStatement()) {
            statement.execute("SCRIPT TO '" + literal + "'");
        }
        if (!Files.isRegularFile(file) || Files.size(file) == 0) {
            throw new ResetException(2, "backup was not written: " + file);
        }
        return file;
    }

    private static void deleteNewsData(Connection conn) throws SQLException {
        conn.setAutoCommit(false);
        try (Statement statement = conn.createStatement()) {
            for (String sql : DELETES) {
                statement.executeUpdate(sql);
            }
            conn.commit();
        } catch (SQLException ex) {
            rollback(conn);
            throw ex;
        }
    }

    private static String display(Path backup) {
        Path absolute = backup.toAbsolutePath().normalize();
        Path cwd = Path.of("").toAbsolutePath().normalize();
        if (absolute.startsWith(cwd)) {
            return "./" + cwd.relativize(absolute);
        }
        return absolute.toString();
    }

    private static Connection open(String url) throws SQLException {
        try {
            Class.forName("org.h2.Driver");
        } catch (ClassNotFoundException ex) {
            throw new SQLException("H2 driver is not on the classpath", ex);
        }
        return DriverManager.getConnection(url, "sa", "");
    }

    private static void rollback(Connection conn) {
        try {
            conn.rollback();
        } catch (SQLException ignored) {
            // The original failure is the one the command reports.
        }
    }

    private void emit(String text) {
        lastOutput = text;
        System.out.print(text);
    }

    private int fail(int code, String message) {
        lastError = message == null || message.isBlank() ? "reset failed" : message;
        System.err.println(lastError);
        return code;
    }

    private static String rootMessage(Throwable ex) {
        String message = ex.getMessage();
        if (message == null || message.isBlank()) {
            return ex.getClass().getSimpleName();
        }
        return ex.getClass().getSimpleName() + ": " + message;
    }

    private static String usage() {
        return """
                usage:
                  NewsDataReset [--db JDBC] [--execute --confirm RESET-NEWS-DATA]
                default is a dry-run and deletes nothing
                default --db %s
                a file URL must set IFEXISTS=TRUE and must not set AUTO_SERVER
                confirmed --execute writes ./data/backups/newsrater-<timestamp>.sql before deleting
                """.formatted(DEFAULT_JDBC_URL);
    }

    private record Command(String jdbcUrl, boolean execute, String confirm) {
    }

    private static final class ResetException extends RuntimeException {
        private final int code;

        private ResetException(int code, String message) {
            super(message);
            this.code = code;
        }
    }
}
