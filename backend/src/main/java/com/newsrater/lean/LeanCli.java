package com.newsrater.lean;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Plain {@code main} for headline-window samples, reviews, and proposals.
 * It does not start Spring and it does not start the ingest scheduler.
 * Run it from {@code backend/} so the default file URL resolves.
 */
public final class LeanCli {

    public static final String DEFAULT_JDBC_URL =
            "jdbc:h2:file:./data/newsrater;AUTO_SERVER=TRUE;IFEXISTS=TRUE";

    private static final Map<String, Set<String>> ALLOWED = Map.of(
            "export", Set.of("db", "from", "to", "out", "blind"),
            "import-reviews", Set.of("db", "file"),
            "import-proposals", Set.of("db", "file"),
            "verify-proposal", Set.of("db", "domain", "from", "to", "model-version", "pattern", "counterexample"));

    private static final Map<String, List<String>> REQUIRED = Map.of(
            "export", List.of("from", "to", "out", "blind"),
            "import-reviews", List.of("file"),
            "import-proposals", List.of("file"),
            "verify-proposal", List.of("domain", "from", "to", "model-version", "pattern", "counterexample"));

    private String lastError = "";

    public static void main(String[] args) {
        System.exit(new LeanCli().run(args));
    }

    public String lastError() {
        return lastError;
    }

    public int run(String[] args) {
        Connection conn = null;
        try {
            if (args == null || args.length == 0 || args[0].startsWith("--")) {
                throw new LeanException(1, usage());
            }
            String command = args[0];
            Map<String, String> opts = options(command, args);
            conn = open(opts.getOrDefault("db", DEFAULT_JDBC_URL));
            conn.setAutoCommit(false);
            LeanDb.requireVersion3(conn);
            switch (command) {
                case "export" -> LeanExport.export(
                        conn, date(opts.get("from"), "--from"), date(opts.get("to"), "--to"),
                        Path.of(opts.get("out")), Path.of(opts.get("blind")));
                case "import-reviews" -> LeanReviews.importReviews(conn, Path.of(opts.get("file")));
                case "import-proposals" -> LeanProposals.importProposals(conn, Path.of(opts.get("file")));
                case "verify-proposal" -> LeanProposals.verify(
                        conn,
                        opts.get("domain"),
                        date(opts.get("from"), "--from"),
                        date(opts.get("to"), "--to"),
                        opts.get("model-version"),
                        opts.get("pattern"),
                        articleKey(opts.get("counterexample")));
                default -> throw new LeanException(1, usage());
            }
            conn.commit();
            return 0;
        } catch (LeanException e) {
            rollback(conn);
            lastError = e.getMessage() == null ? "lean command failed" : e.getMessage();
            System.err.println(lastError);
            return e.code;
        } catch (Exception e) {
            rollback(conn);
            lastError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            System.err.println(e.getClass().getSimpleName() + ": " + lastError);
            return 2;
        } finally {
            close(conn);
        }
    }

    private static Map<String, String> options(String command, String[] args) {
        Set<String> allowed = ALLOWED.get(command);
        if (allowed == null) {
            throw new LeanException(1, usage());
        }
        Map<String, String> opts = new LinkedHashMap<>();
        for (int i = 1; i < args.length; i++) {
            String arg = args[i];
            if (!arg.startsWith("--") || arg.length() < 3) {
                throw new LeanException(1, "unexpected argument: " + arg);
            }
            String key = arg.substring(2);
            if (!allowed.contains(key)) {
                throw new LeanException(1, "unknown option --" + key);
            }
            if (i + 1 >= args.length || args[i + 1].startsWith("--")) {
                throw new LeanException(1, "missing value for --" + key);
            }
            opts.put(key, args[++i]);
        }
        for (String key : REQUIRED.get(command)) {
            if (!opts.containsKey(key)) {
                throw new LeanException(1, "missing --" + key);
            }
        }
        return opts;
    }

    private static LocalDate date(String value, String flag) {
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new LeanException(1, flag + " is not a date");
        }
    }

    private static long articleKey(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new LeanException(1, "counterexample is not an article key");
        }
    }

    private static Connection open(String url) throws SQLException {
        try {
            Class.forName("org.h2.Driver");
        } catch (ClassNotFoundException e) {
            throw new SQLException("H2 driver is not on the classpath", e);
        }
        return DriverManager.getConnection(url, "sa", "");
    }

    private static void rollback(Connection conn) {
        if (conn == null) {
            return;
        }
        try {
            conn.rollback();
        } catch (SQLException ignored) {
            // The original failure is the one the command reports.
        }
    }

    private static void close(Connection conn) {
        if (conn == null) {
            return;
        }
        try {
            conn.close();
        } catch (SQLException ignored) {
            // The command already finished.
        }
    }

    private static String usage() {
        return """
                usage:
                  export --from DATE --to DATE --out AUDIT.jsonl --blind BLIND.jsonl [--db JDBC]
                  import-reviews --file REVIEWS.jsonl [--db JDBC]
                  import-proposals --file PROPOSALS.jsonl [--db JDBC]
                  verify-proposal --domain DOMAIN --from DATE --to DATE --model-version V --pattern TEXT --counterexample ARTICLE_KEY [--db JDBC]
                default --db %s
                """.formatted(DEFAULT_JDBC_URL);
    }
}
