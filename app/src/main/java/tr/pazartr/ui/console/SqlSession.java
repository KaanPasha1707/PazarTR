package tr.pazartr.ui.console;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLWarning;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.postgresql.core.BaseConnection;
import org.postgresql.core.TransactionState;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;

import tr.pazartr.db.Database;
import tr.pazartr.db.TableData;

/**
 * One psql-like database session for the SQL console: its own connection (so two console windows
 * are two independent transactions, which is what the locking demo needs), auto-commit unless the
 * user types BEGIN, psql variables ({@code \gset} and {@code :name}) and a few meta commands.
 * No Swing here, so the demo scripts can be checked by unit tests.
 */
public final class SqlSession implements AutoCloseable {

    public static final int MAX_ROWS = 2000;

    public enum Tx { IDLE, OPEN, FAILED }

    public enum Kind { INFO, OK, NOTICE, ERROR, TABLE, PLAN }

    /** One piece of output: a message, a result table or an EXPLAIN plan. */
    public record Output(Kind kind, String text, TableData table) {
        static Output msg(Kind k, String t) {
            return new Output(k, t, null);
        }
    }

    /** Outcome of one run: ok, or the first error (message + SQLSTATE). */
    public record Result(boolean ok, String error, String sqlState, boolean autoRolledBack) {
    }

    private final Connection conn;
    private final int pid;
    private final Map<String, String> vars = new HashMap<>();
    private volatile Statement running;

    public SqlSession(Database db) throws SQLException {
        conn = db.connect();
        conn.setAutoCommit(true);
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT pg_backend_pid()")) {
            rs.next();
            pid = rs.getInt(1);
        }
    }

    /** PostgreSQL process id of this session (visible in pg_stat_activity / pg_locks). */
    public int pid() {
        return pid;
    }

    public Tx tx() {
        try {
            TransactionState s = conn.unwrap(BaseConnection.class).getTransactionState();
            return switch (s) {
                case OPEN -> Tx.OPEN;
                case FAILED -> Tx.FAILED;
                default -> Tx.IDLE;
            };
        } catch (SQLException e) {
            return Tx.IDLE;
        }
    }

    /** Stops the statement that is running now (e.g. one waiting for a lock). */
    public void cancel() {
        Statement s = running;
        if (s != null) {
            try {
                s.cancel();
            } catch (SQLException ignored) {
                // nothing running anymore
            }
        }
    }

    /**
     * Runs a script statement by statement. Stops at the first error. If the script itself opened
     * the transaction that failed (e.g. "BEGIN; bad INSERT; ROLLBACK;"), it is rolled back
     * automatically so the console is usable again, just like the ROLLBACK the script never reached.
     */
    public Result run(String script, Consumer<Output> out) {
        Tx before = tx();
        for (SqlScript.Unit u : SqlScript.parse(script)) {
            try {
                if (u.kind() == SqlScript.Kind.META) {
                    meta(u.text(), out);
                } else {
                    statement(substitute(u.text()), u.gset(), out);
                }
            } catch (SQLException e) {
                String state = e.getSQLState();
                out.accept(Output.msg(Kind.ERROR, describe(e)));
                boolean rolledBack = false;
                if (before == Tx.IDLE && tx() == Tx.FAILED) {
                    try (Statement st = conn.createStatement()) {
                        st.execute("ROLLBACK");
                        rolledBack = true;
                        out.accept(Output.msg(Kind.INFO,
                                "Hata nedeniyle bu betiğin başlattığı işlem geri alındı (ROLLBACK). Veritabanında hiçbir şey değişmedi."));
                    } catch (SQLException ignored) {
                        // connection broken; reported above
                    }
                } else if (tx() == Tx.FAILED) {
                    out.accept(Output.msg(Kind.INFO,
                            "İşlem (transaction) hatalı durumda: devam etmek için ROLLBACK düğmesine basın."));
                }
                return new Result(false, e.getMessage(), state, rolledBack);
            }
        }
        return new Result(true, null, null, false);
    }

    private void statement(String sql, boolean gset, Consumer<Output> out) throws SQLException {
        String kw = firstKeyword(sql);
        try (Statement st = conn.createStatement()) {
            st.setMaxRows(MAX_ROWS + 1);
            running = st;
            boolean isResult;
            try {
                isResult = st.execute(sql);
            } finally {
                running = null;
            }
            warnings(st.getWarnings(), out);
            int resultNo = 0;
            while (true) {
                if (isResult) {
                    try (ResultSet rs = st.getResultSet()) {
                        TableData t = TableData.from(rs);
                        resultNo++;
                        if (gset && resultNo == 1) setVariables(t, out);
                        else emitTable(t, kw, out);
                    }
                } else {
                    int n = st.getUpdateCount();
                    if (n == -1) break;
                    out.accept(Output.msg(Kind.OK, tag(kw, n)));
                }
                isResult = st.getMoreResults();
            }
        }
    }

    private static void emitTable(TableData t, String kw, Consumer<Output> out) {
        if (t.columns().size() == 1 && "QUERY PLAN".equalsIgnoreCase(t.columns().get(0))) {
            StringBuilder b = new StringBuilder();
            for (Object[] r : t.rows()) b.append(r[0]).append('\n');
            out.accept(new Output(Kind.PLAN, b.toString(), t));
            return;
        }
        TableData shown = t;
        String note = "";
        if (t.size() > MAX_ROWS) {
            shown = new TableData(t.columns(), t.rows().subList(0, MAX_ROWS));
            note = " (ilk " + MAX_ROWS + " satır gösteriliyor)";
        }
        out.accept(new Output(Kind.TABLE, kw + ": " + shown.size() + " satır" + note, shown));
    }

    private void setVariables(TableData t, Consumer<Output> out) {
        if (t.isEmpty()) {
            out.accept(Output.msg(Kind.NOTICE, "\\gset: sorgu satır döndürmedi, değişken atanmadı."));
            return;
        }
        List<String> set = new ArrayList<>();
        for (int i = 0; i < t.columns().size(); i++) {
            Object v = t.rows().get(0)[i];
            String name = t.columns().get(i);
            vars.put(name, v == null ? "NULL" : v.toString());
            set.add(":" + name + " = " + vars.get(name));
        }
        out.accept(Output.msg(Kind.OK, "Değişken atandı: " + String.join(", ", set)));
    }

    private static final Pattern VAR = Pattern.compile("(?<![:\\w]):([A-Za-z_][A-Za-z0-9_]*)");

    /** psql-style :name substitution (casts like ::int are left alone). */
    String substitute(String sql) {
        if (vars.isEmpty()) return sql;
        Matcher m = VAR.matcher(sql);
        StringBuilder b = new StringBuilder();
        while (m.find()) {
            String v = vars.get(m.group(1));
            m.appendReplacement(b, Matcher.quoteReplacement(v != null ? v : m.group()));
        }
        m.appendTail(b);
        return b.toString();
    }

    private static void warnings(SQLWarning w, Consumer<Output> out) {
        for (; w != null; w = w.getNextWarning()) {
            out.accept(Output.msg(Kind.NOTICE, "UYARI/NOT: " + w.getMessage()));
        }
    }

    private static String tag(String kw, int n) {
        return switch (kw) {
            case "BEGIN", "START" -> "BEGIN: işlem (transaction) başladı. COMMIT veya ROLLBACK yapılana kadar değişiklikler kalıcı değil.";
            case "COMMIT", "END" -> "COMMIT: işlem kalıcı hale getirildi.";
            case "ROLLBACK", "ABORT" -> "ROLLBACK: işlemdeki tüm değişiklikler geri alındı.";
            case "INSERT", "UPDATE", "DELETE", "MERGE" -> kw + ": " + n + " satır etkilendi.";
            case "" -> "Tamam.";
            default -> kw + ": tamam.";
        };
    }

    static String firstKeyword(String sql) {
        String s = sql.strip();
        while (true) {
            if (s.startsWith("--")) {
                int e = s.indexOf('\n');
                s = e < 0 ? "" : s.substring(e + 1).strip();
            } else if (s.startsWith("/*")) {
                int e = s.indexOf("*/");
                s = e < 0 ? "" : s.substring(e + 2).strip();
            } else {
                break;
            }
        }
        int end = 0;
        while (end < s.length() && Character.isLetter(s.charAt(end))) end++;
        return s.substring(0, end).toUpperCase(Locale.ROOT);
    }

    static String describe(SQLException e) {
        StringBuilder b = new StringBuilder("HATA");
        if (e.getSQLState() != null) b.append(" [SQLSTATE ").append(e.getSQLState()).append(']');
        b.append(": ");
        if (e instanceof PSQLException pe && pe.getServerErrorMessage() != null) {
            ServerErrorMessage m = pe.getServerErrorMessage();
            b.append(m.getMessage());
            if (m.getDetail() != null) b.append("\n  Ayrıntı: ").append(m.getDetail());
            if (m.getHint() != null) b.append("\n  İpucu: ").append(m.getHint());
            if (m.getConstraint() != null) b.append("\n  Kısıt: ").append(m.getConstraint());
            if (m.getWhere() != null && m.getWhere().contains("PL/pgSQL")) {
                b.append("\n  Kaynak: ").append(m.getWhere().lines().findFirst().orElse(""));
            }
        } else {
            b.append(e.getMessage());
        }
        if ("57014".equals(e.getSQLState())) b.append("\n  (Sorgu kullanıcı tarafından durduruldu.)");
        return b.toString();
    }

    // ------------------------------------------------------------------ psql meta commands

    public static final String META_HELP = """
            Desteklenen psql komutları:
              \\dt          tablolar (yaklaşık satır sayısı ve boyut)
              \\d TABLO     bir tablonun sütunları, kısıtları, indeksleri ve trigger'ları
              \\di          indeksler
              \\df          fonksiyonlar (trigger fonksiyonları)
              \\dT          ENUM tipleri ve değerleri
              \\?           bu yardım
            Ayrıca: SORGU \\gset  -> ilk satırı değişkenlere yazar, sonra :degisken ile kullanılır.""";

    private void meta(String cmd, Consumer<Output> out) throws SQLException {
        String[] p = cmd.split("\\s+", 2);
        String arg = p.length > 1 ? p[1].strip().replace("\"", "").toLowerCase(Locale.ROOT) : null;
        switch (p[0]) {
            case "\\dt", "\\dt+" -> query(out, "\\dt", """
                    SELECT c.relname AS "Tablo", greatest(c.reltuples, 0)::bigint AS "Yaklaşık satır",
                           pg_size_pretty(pg_total_relation_size(c.oid)) AS "Boyut (indeksler dahil)"
                    FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
                    WHERE n.nspname = 'public' AND c.relkind = 'r' ORDER BY 1""");
            case "\\d", "\\d+" -> {
                if (arg == null) {
                    meta("\\dt", out);
                    return;
                }
                String t = arg.replace("'", "");
                query(out, "Sütunlar: " + t, """
                        SELECT a.attname AS "Sütun", format_type(a.atttypid, a.atttypmod) AS "Tip",
                               CASE WHEN a.attnotnull THEN 'NOT NULL' ELSE '' END AS "Boş olamaz",
                               pg_get_expr(d.adbin, d.adrelid) AS "Varsayılan",
                               CASE WHEN a.attidentity <> '' THEN 'IDENTITY' ELSE '' END AS "Kimlik"
                        FROM pg_attribute a LEFT JOIN pg_attrdef d ON d.adrelid = a.attrelid AND d.adnum = a.attnum
                        WHERE a.attrelid = '%s'::regclass AND a.attnum > 0 AND NOT a.attisdropped
                        ORDER BY a.attnum""".formatted(t));
                query(out, "Kısıtlar: " + t, """
                        SELECT conname AS "Kısıt",
                               CASE contype WHEN 'p' THEN 'PRIMARY KEY' WHEN 'f' THEN 'FOREIGN KEY' WHEN 'u' THEN 'UNIQUE'
                                            WHEN 'c' THEN 'CHECK' WHEN 't' THEN 'TRIGGER' ELSE contype::text END AS "Tür",
                               pg_get_constraintdef(oid) AS "Tanım"
                        FROM pg_constraint WHERE conrelid = '%s'::regclass ORDER BY contype, conname""".formatted(t));
                query(out, "İndeksler: " + t, """
                        SELECT indexname AS "İndeks", indexdef AS "Tanım" FROM pg_indexes
                        WHERE schemaname = 'public' AND tablename = '%s' ORDER BY 1""".formatted(t));
                query(out, "Trigger'lar: " + t, """
                        SELECT tgname AS "Trigger", pg_get_triggerdef(oid) AS "Tanım" FROM pg_trigger
                        WHERE tgrelid = '%s'::regclass AND NOT tgisinternal ORDER BY 1""".formatted(t));
            }
            case "\\di", "\\di+" -> query(out, "\\di", """
                    SELECT indexname AS "İndeks", tablename AS "Tablo", indexdef AS "Tanım" FROM pg_indexes
                    WHERE schemaname = 'public' ORDER BY tablename, indexname""");
            case "\\df", "\\df+" -> query(out, "\\df", """
                    SELECT p.proname AS "Fonksiyon", pg_get_function_result(p.oid) AS "Döndürür",
                           pg_get_function_arguments(p.oid) AS "Argümanlar"
                    FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace
                    WHERE n.nspname = 'public' ORDER BY 1""");
            case "\\dT", "\\dT+" -> query(out, "\\dT", """
                    SELECT t.typname AS "ENUM tipi", string_agg(e.enumlabel, ', ' ORDER BY e.enumsortorder) AS "Değerler"
                    FROM pg_type t JOIN pg_enum e ON e.enumtypid = t.oid
                    JOIN pg_namespace n ON n.oid = t.typnamespace WHERE n.nspname = 'public'
                    GROUP BY t.typname ORDER BY 1""");
            case "\\?", "\\h", "\\help" -> out.accept(Output.msg(Kind.INFO, META_HELP));
            default -> out.accept(Output.msg(Kind.NOTICE, "Bu konsol '" + p[0] + "' komutunu desteklemiyor.\n" + META_HELP));
        }
    }

    private void query(Consumer<Output> out, String title, String sql) throws SQLException {
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            TableData t = TableData.from(rs);
            out.accept(new Output(Kind.TABLE, title + ": " + t.size() + " satır", t));
        }
    }

    @Override
    public void close() {
        try {
            conn.close();
        } catch (SQLException ignored) {
            // closing anyway
        }
    }
}
