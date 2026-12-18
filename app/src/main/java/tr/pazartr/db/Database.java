package tr.pazartr.db;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Database layer entry point (3-tier: Swing UI -> services -> PostgreSQL via JDBC).
 *
 * <p>{@link #tx} is the only way services run multi-statement work: it opens a connection with
 * auto-commit off, runs the work, COMMITs on success and ROLLBACKs on <em>any</em> exception.
 * This is the BEGIN / COMMIT / ROLLBACK architecture required by report section 2.2(2).
 */
public final class Database {

    @FunctionalInterface
    public interface SqlWork<T> {
        T run(Connection c) throws SQLException;
    }

    private final String url;
    private final String user;
    private final String password;

    public Database(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    /** Reads PGHOST/PGPORT/PGDATABASE/PGUSER/PGPASSWORD from env, then ./.env or ../.env, then defaults. */
    public static Database fromEnvironment() {
        Map<String, String> cfg = new HashMap<>();
        for (Path p : List.of(Path.of(".env"), Path.of("..", ".env"))) {
            if (Files.isRegularFile(p)) {
                try {
                    for (String line : Files.readAllLines(p)) {
                        line = line.strip();
                        int eq = line.indexOf('=');
                        if (line.isEmpty() || line.startsWith("#") || eq < 0) continue;
                        cfg.putIfAbsent(line.substring(0, eq).strip(), line.substring(eq + 1).strip());
                    }
                } catch (IOException ignored) {
                    // fall back to defaults
                }
                break;
            }
        }
        System.getenv().forEach((k, v) -> { if (k.startsWith("PG")) cfg.put(k, v); });
        String host = cfg.getOrDefault("PGHOST", "localhost");
        String port = cfg.getOrDefault("PGPORT", "5432");
        String db = cfg.getOrDefault("PGDATABASE", "pazartr");
        return new Database(jdbcUrl(host, Integer.parseInt(port), db),
                cfg.getOrDefault("PGUSER", "pazartr"), cfg.getOrDefault("PGPASSWORD", "pazartr"));
    }

    /** stringtype=unspecified lets setString() bind to PostgreSQL ENUM columns. */
    public static String jdbcUrl(String host, int port, String db) {
        return "jdbc:postgresql://" + host + ":" + port + "/" + db
                + "?stringtype=unspecified&ApplicationName=PazarTR";
    }

    /** JDBC URL, for status lines. */
    public String url() {
        return url;
    }

    /** Database user of this connection factory. */
    public String user() {
        return user;
    }

    /** Same database, different login (the role users of db/06_roles.sql). */
    public Database as(String otherUser, String otherPassword) {
        return new Database(url, otherUser, otherPassword);
    }

    public Connection connect() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }

    /** Runs {@code work} as ONE transaction: COMMIT if it returns, ROLLBACK if it throws. */
    public <T> T tx(SqlWork<T> work) {
        try (Connection c = connect()) {
            c.setAutoCommit(false);
            c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            try {
                T result = work.run(c);
                c.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw DbErrors.wrap(e);
        }
    }

    /** Single read or single-statement work in auto-commit mode. */
    public <T> T read(SqlWork<T> work) {
        try (Connection c = connect()) {
            return work.run(c);
        } catch (SQLException e) {
            throw DbErrors.wrap(e);
        }
    }

    public TableData table(String sql, Object... params) {
        return read(c -> query(c, sql, params));
    }

    public int update(String sql, Object... params) {
        return read(c -> execute(c, sql, params));
    }

    // ---------- helpers usable inside tx(...) ----------

    public static PreparedStatement prepare(Connection c, String sql, Object... params) throws SQLException {
        PreparedStatement ps = c.prepareStatement(sql);
        for (int i = 0; i < params.length; i++) {
            ps.setObject(i + 1, params[i]);
        }
        return ps;
    }

    public static TableData query(Connection c, String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = prepare(c, sql, params); ResultSet rs = ps.executeQuery()) {
            return TableData.from(rs);
        }
    }

    public static int execute(Connection c, String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = prepare(c, sql, params)) {
            return ps.executeUpdate();
        }
    }

    /** Executes INSERT ... RETURNING / SELECT that yields one integer (or null if no row). */
    public static Integer queryInt(Connection c, String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = prepare(c, sql, params); ResultSet rs = ps.executeQuery()) {
            return rs.next() ? (Integer) rs.getObject(1, Integer.class) : null;
        }
    }
}
