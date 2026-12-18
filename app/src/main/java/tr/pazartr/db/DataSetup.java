package tr.pazartr.db;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.function.Consumer;
import java.util.zip.GZIPInputStream;

import org.postgresql.PGConnection;
import org.postgresql.copy.CopyManager;

/**
 * Builds the PazarTR database from what is packed inside the jar:
 * <ol>
 *   <li>{@code db/01_schema.sql … 04_reference_data.sql}: the same files Docker and the tests use;</li>
 *   <li>{@code seed/*.csv.gz}: the synthetic data set made by {@code seed/generate.py} (3,000 users,
 *       6,000 listings, 744 orders, 300,000 view-log rows), bulk-loaded with {@code COPY}.</li>
 * </ol>
 *
 * <p>The CSV files were generated at a fixed moment (the "anchor" in {@code seed/manifest.properties}).
 * While loading, every date/time column is moved forward by (now - anchor), so the data always looks
 * fresh: the "last 30 days" reports and the "last 24 hours" benchmark query have rows on any day.
 * The whole data load is ONE transaction (the deferred "every listing has its subtype row" trigger
 * is checked at COMMIT), exactly like the Python loader.
 */
public final class DataSetup {

    /** Order matters: tables before triggers that reference them, reference data last. */
    public static final List<String> SQL_FILES = List.of(
            "01_schema.sql", "02_triggers.sql", "03_indexes.sql", "04_reference_data.sql",
            "05_views.sql", "06_roles.sql");

    private static final String[][] SEQUENCES = {
        {"adres", "adresid"}, {"kullanici", "kullaniciid"}, {"magaza", "magazaid"}, {"kullanici_cuzdan", "cuzdanid"},
        {"kategori", "kategoriid"}, {"ilan", "ilanid"}, {"fiyat_gecmisi", "gecmisid"}, {"siparis", "siparisid"},
        {"havuz_hesabi", "havuzid"}, {"kargo_takip", "kargoid"}, {"cuzdan_hareketi", "hareketid"},
        {"bildirim", "bildirimid"}, {"mesaj", "mesajid"}, {"ilan_goruntulenme_log", "logid"}};

    private DataSetup() {
    }

    /** True when the schema exists and the demo data is loaded. */
    public static boolean isReady(Database db) {
        try (Connection c = db.connect(); Statement st = c.createStatement();
             var rs = st.executeQuery("""
                     SELECT to_regclass('public.ilan_goruntulenme_log') IS NOT NULL
                        AND to_regclass('public.v_escrow_bekleyen') IS NOT NULL
                        AND EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'pazartr_musteri')""")) {
            rs.next();
            if (!rs.getBoolean(1)) return false;
            try (var r2 = st.executeQuery("SELECT EXISTS (SELECT 1 FROM ilan) AND EXISTS (SELECT 1 FROM ilan_goruntulenme_log)")) {
                r2.next();
                return r2.getBoolean(1);
            }
        } catch (SQLException e) {
            return false;
        }
    }

    /** Wipes everything in schema public and rebuilds schema + demo data. */
    public static void rebuild(Database db, Consumer<String> progress) {
        try (Connection c = db.connect()) {
            c.setAutoCommit(true);
            progress.accept("Eski veriler siliniyor…");
            try (Statement st = c.createStatement()) {
                // other sessions (e.g. a forgotten console with an open transaction) would block the DROP
                st.execute("SELECT pg_terminate_backend(pid) FROM pg_stat_activity "
                        + "WHERE datname = current_database() AND pid <> pg_backend_pid()");
            } catch (SQLException ignored) {
                // not allowed for a non-superuser on an external server: continue anyway
            }
            try (Statement st = c.createStatement()) {
                st.execute("DROP SCHEMA IF EXISTS public CASCADE");
                st.execute("CREATE SCHEMA public");          // access rights: db/06_roles.sql
            }
            installSchema(c, progress);
            loadSeed(c, progress);
        } catch (SQLException e) {
            throw DbErrors.wrap(e);
        }
    }

    /** Runs db/*.sql (packed in the jar) on an empty schema. */
    public static void installSchema(Connection c, Consumer<String> progress) throws SQLException {
        for (String f : SQL_FILES) {
            progress.accept("Şema kuruluyor: db/" + f);
            try (Statement st = c.createStatement()) {
                st.execute(resource("/db/" + f));
            }
        }
    }

    /** Bulk-loads seed/*.csv.gz in one transaction, shifting timestamps to "now". */
    public static void loadSeed(Connection c, Consumer<String> progress) throws SQLException {
        Properties m = new Properties();
        try (InputStream in = open("/seed/manifest.properties")) {
            m.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        OffsetDateTime anchor = OffsetDateTime.parse(m.getProperty("anchor"));
        long shiftSec = Duration.between(anchor, OffsetDateTime.now()).getSeconds();
        long shiftDays = Math.floorDiv(shiftSec, 86_400L);
        boolean gz = Boolean.parseBoolean(m.getProperty("gzip", "true"));
        String[] tables = m.getProperty("tables").split(",");

        boolean auto = c.getAutoCommit();
        c.setAutoCommit(false);
        try {
            CopyManager copy = c.unwrap(PGConnection.class).getCopyAPI();
            for (int i = 0; i < tables.length; i++) {
                String t = tables[i].strip();
                progress.accept(String.format("Veri yükleniyor (%d/%d): %s", i + 1, tables.length, t));
                String res = String.format("/seed/%02d_%s.csv%s", i, t, gz ? ".gz" : "");
                try (InputStream raw = open(res);
                     BufferedReader r = new BufferedReader(new InputStreamReader(
                             gz ? new GZIPInputStream(raw, 1 << 16) : raw, StandardCharsets.UTF_8), 1 << 16)) {
                    String header = r.readLine();
                    try (Statement st = c.createStatement()) {
                        st.execute("CREATE TEMP TABLE stg (LIKE " + t + ") ON COMMIT DROP");
                    }
                    copy.copyIn("COPY stg (" + header + ") FROM STDIN WITH (FORMAT csv)", r);
                    shiftTimes(c, t, header, shiftSec, shiftDays);
                    try (Statement st = c.createStatement()) {
                        st.execute("INSERT INTO " + t + " (" + header + ") SELECT " + header + " FROM stg");
                        st.execute("DROP TABLE stg");
                    }
                } catch (IOException e) {
                    throw new UncheckedIOException("Gömülü veri okunamadı: " + res, e);
                }
            }
            progress.accept("Sayaçlar (sequence) ayarlanıyor…");
            try (Statement st = c.createStatement()) {
                for (String[] s : SEQUENCES) {
                    st.execute("SELECT setval(pg_get_serial_sequence('" + s[0] + "','" + s[1] + "'), "
                            + "(SELECT coalesce(max(" + s[1] + "), 1) FROM " + s[0] + "))");
                }
            }
            progress.accept("Kaydediliyor (COMMIT)…");
            c.commit();
        } catch (SQLException | RuntimeException e) {
            c.rollback();
            throw e;
        } finally {
            c.setAutoCommit(auto);
        }
        progress.accept("İstatistikler güncelleniyor (ANALYZE)…");
        boolean a2 = c.getAutoCommit();
        c.setAutoCommit(true);
        try (Statement st = c.createStatement()) {
            st.execute("ANALYZE");
        } finally {
            c.setAutoCommit(a2);
        }
    }

    /** Moves every timestamp/date column of the staging table by the anchor shift. */
    private static void shiftTimes(Connection c, String table, String header, long sec, long days) throws SQLException {
        List<String> sets = new ArrayList<>();
        var cols = Database.query(c, """
                SELECT column_name, data_type FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = ?
                  AND data_type IN ('timestamp with time zone', 'timestamp without time zone', 'date')
                """, table);
        List<String> present = List.of(header.split(","));
        for (Object[] r : cols.rows()) {
            String col = (String) r[0];
            if (!present.contains(col)) continue;
            sets.add("date".equals(r[1]) ? col + " = " + col + " + " + days
                    : col + " = " + col + " + make_interval(secs => " + sec + ")");
        }
        if (sets.isEmpty() || sec == 0) return;
        try (Statement st = c.createStatement()) {
            st.execute("UPDATE stg SET " + String.join(", ", sets));
        }
    }

    // ------------------------------------------------------------------ resources

    public static String resource(String path) {
        try (InputStream in = open(path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static InputStream open(String path) throws IOException {
        InputStream in = DataSetup.class.getResourceAsStream(path);
        if (in == null) throw new IOException("Jar içinde bulunamadı: " + path);
        return in;
    }

    /** Row counts for the status line. */
    public static String summary(Database db) {
        try {
            Object[] r = db.table("""
                    SELECT (SELECT count(*) FROM kullanici), (SELECT count(*) FROM ilan),
                           (SELECT count(*) FROM siparis), (SELECT count(*) FROM ilan_goruntulenme_log)
                    """).rows().get(0);
            return String.format(java.util.Locale.of("tr", "TR"),
                    "%,d kullanıcı · %,d ilan · %,d sipariş · %,d görüntülenme kaydı",
                    ((Number) r[0]).longValue(), ((Number) r[1]).longValue(),
                    ((Number) r[2]).longValue(), ((Number) r[3]).longValue());
        } catch (RuntimeException e) {
            return "(sayılar okunamadı: " + e.getMessage() + ")";
        }
    }
}
