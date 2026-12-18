package tr.pazartr.service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tr.pazartr.db.Database;
import tr.pazartr.db.DbErrors;
import tr.pazartr.db.TableData;

/**
 * Admin 4.3 Analitik Raporlama ve İndeks Performans İzleme (Kaan, B8).
 * Query text lives in {@code src/main/resources/analytics.sql}.
 */
public final class AnalyticsService {

    /** Indexes on the 250k-row log that the benchmark removes for the "non-indexed" run. */
    public static final List<String> LOG_INDEXES = List.of("ix_log_ilan_zaman", "ix_log_kullanici", "ix_log_zaman");

    private final Database db;
    private final Map<String, String> queries;

    public AnalyticsService(Database db) {
        this.db = db;
        this.queries = load();
    }

    // ---------------------------------------------------------------- named queries

    public static Map<String, String> load() {
        try (InputStream in = AnalyticsService.class.getResourceAsStream("/analytics.sql")) {
            if (in == null) throw new IllegalStateException("analytics.sql not on classpath");
            String all = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            Map<String, String> out = new LinkedHashMap<>();
            String name = null;
            StringBuilder sb = new StringBuilder();
            for (String line : all.split("\n")) {
                if (line.startsWith("-- name:")) {
                    if (name != null) out.put(name, clean(sb));
                    name = line.substring(8).strip();
                    sb.setLength(0);
                } else if (name != null) {
                    sb.append(line).append('\n');
                }
            }
            if (name != null) out.put(name, clean(sb));
            return out;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String clean(StringBuilder sb) {
        String s = sb.toString().strip();
        return s.endsWith(";") ? s.substring(0, s.length() - 1) : s;
    }

    public String sql(String name) {
        String s = queries.get(name);
        if (s == null) throw new IllegalArgumentException("Unknown query " + name);
        return s;
    }

    public TableData run(String name, Object... params) {
        return db.table(sql(name), params);
    }

    public TableData categorySales30d()      { return run("kategori_satis_30g"); }
    public TableData opportunities()         { return run("firsat_ilanlari"); }
    public TableData rankingInCategory(int topN) { return run("kategori_ici_siralama", topN, topN); }
    public TableData storeScorecard()        { return run("magaza_karnesi"); }
    public TableData priceDropEffect()       { return run("fiyat_dusus_etkisi"); }
    public TableData monthlyRevenue()        { return run("aylik_ciro"); }
    public TableData conversion()            { return run("donusum_orani"); }

    // ---------------------------------------------------------------- 4) viewers of a listing

    /** All fields optional. Filters are appended to the WHERE clause, so the DB does the filtering. */
    public record ViewerFilter(String il, String ilce, String mahalle, String cihaz, OffsetDateTime from,
                               OffsetDateTime to) {
        public static ViewerFilter none() {
            return new ViewerFilter(null, null, null, null, null, null);
        }
    }

    public TableData viewers(int ilanId, ViewerFilter f) {
        return withFilter("ilan_goruntuleyenler", ilanId, f);
    }

    public TableData viewersByProvince(int ilanId, ViewerFilter f) {
        return withFilter("ilan_goruntuleyen_il_dagilimi", ilanId, f);
    }

    private TableData withFilter(String name, int ilanId, ViewerFilter f) {
        StringBuilder cond = new StringBuilder();
        List<Object> p = new ArrayList<>();
        p.add(ilanId);
        if (!Models.blank(f.il())) { cond.append(" AND a.il = ?"); p.add(f.il()); }
        if (!Models.blank(f.ilce())) { cond.append(" AND a.ilce = ?"); p.add(f.ilce()); }
        if (!Models.blank(f.mahalle())) { cond.append(" AND a.mahalle = ?"); p.add(f.mahalle()); }
        if (!Models.blank(f.cihaz())) { cond.append(" AND l.cihaztipi = ?"); p.add(f.cihaz()); }
        if (f.from() != null) { cond.append(" AND l.goruntulenmezamani >= ?"); p.add(f.from()); }
        if (f.to() != null) { cond.append(" AND l.goruntulenmezamani < ?"); p.add(f.to()); }
        return db.table(sql(name).replace("/*FILTRE*/", cond.toString()), p.toArray());
    }

    public Integer mostViewedListing() {
        return (Integer) db.table("""
                SELECT ilanid FROM ilan_goruntulenme_log GROUP BY ilanid ORDER BY count(*) DESC LIMIT 1
                """).scalar();
    }

    public long logRowCount() {
        return ((Number) db.table("SELECT count(*) FROM ilan_goruntulenme_log").scalar()).longValue();
    }

    // ---------------------------------------------------------------- indexed vs. non-indexed

    public record BenchmarkCase(String name, String sql, Object[] params) {
    }

    public record Plan(double executionMs, double planningMs, double totalCost, String topNode, String text) {
    }

    public record BenchmarkResult(BenchmarkCase c, Plan indexed, Plan noIndex) {
        public double speedup() {
            return indexed.executionMs() <= 0 ? 0 : noIndex.executionMs() / indexed.executionMs();
        }
    }

    /** Representative queries on the log table, with parameters taken from the current data. */
    public List<BenchmarkCase> benchmarkCases() {
        Integer ilan = mostViewedListing();
        if (ilan == null) throw new BusinessException("Log tablosu boş; önce sentetik veriyi yükleyin.");
        Integer user = (Integer) db.table("SELECT kullaniciid FROM ilan_goruntulenme_log ORDER BY logid DESC LIMIT 1").scalar();
        String viewersSql = sql("ilan_goruntuleyenler").replace("/*FILTRE*/",
                " AND l.goruntulenmezamani >= now() - interval '30 days'");
        return List.of(
                new BenchmarkCase("1) İlanı görüntüleyenler (ilan #" + ilan + ", son 30 gün)", viewersSql,
                        new Object[] {ilan}),
                new BenchmarkCase("2) Kullanıcının son 50 görüntülemesi (kullanıcı #" + user + ")", """
                        SELECT l.ilanid, l.goruntulenmezamani FROM ilan_goruntulenme_log l
                        WHERE l.kullaniciid = ? ORDER BY l.goruntulenmezamani DESC LIMIT 50""", new Object[] {user}),
                new BenchmarkCase("3) Son 24 saatin cihaz dağılımı", """
                        SELECT cihaztipi, count(*) FROM ilan_goruntulenme_log
                        WHERE goruntulenmezamani >= now() - interval '1 day' GROUP BY cihaztipi""", new Object[] {}),
                new BenchmarkCase("4) Tek ilanın görüntülenme sayısı (ilan #" + ilan + ")", """
                        SELECT count(*) FROM ilan_goruntulenme_log WHERE ilanid = ?""", new Object[] {ilan}),
                // same LATERAL as report 6, limited to the 50 latest drops: without the index every
                // drop is a full scan of the log (all ~2,000 drops would take minutes)
                new BenchmarkCase("5) Fiyat düşüşü etkisi (±7 gün, son 50 düşüş)", """
                        SELECT fg.gecmisid, v.once, v.sonra
                        FROM (SELECT * FROM fiyat_gecmisi WHERE yenifiyat < eskifiyat
                              ORDER BY degisimtarihi DESC LIMIT 50) fg
                        CROSS JOIN LATERAL (
                            SELECT count(*) FILTER (WHERE l.goruntulenmezamani <  fg.degisimtarihi) AS once,
                                   count(*) FILTER (WHERE l.goruntulenmezamani >= fg.degisimtarihi) AS sonra
                            FROM ilan_goruntulenme_log l
                            WHERE l.ilanid = fg.ilanid
                              AND l.goruntulenmezamani >= fg.degisimtarihi - interval '7 days'
                              AND l.goruntulenmezamani <  fg.degisimtarihi + interval '7 days') v""",
                        new Object[] {}));
    }

    /**
     * Runs each case with the log indexes, then again inside a transaction that DROPs them and is
     * ROLLed BACK afterwards (PostgreSQL DDL is transactional), so the indexes are never really lost.
     * Each measurement is the median of {@code repeats} EXPLAIN ANALYZE runs.
     */
    public List<BenchmarkResult> benchmark(int repeats) {
        List<BenchmarkCase> cases = benchmarkCases();
        List<BenchmarkResult> out = new ArrayList<>();
        try (Connection c = db.connect()) {
            c.setAutoCommit(false);
            try (Statement st = c.createStatement()) {
                st.execute("ANALYZE ilan_goruntulenme_log");
            }
            c.commit();
            List<Plan> withIdx = new ArrayList<>();
            for (BenchmarkCase bc : cases) withIdx.add(measure(c, bc, repeats));
            c.commit();

            List<Plan> without = new ArrayList<>();
            try (Statement st = c.createStatement()) {
                st.execute("SET LOCAL lock_timeout = '5s'");
                st.execute("DROP INDEX IF EXISTS " + String.join(", ", LOG_INDEXES));
            }
            for (BenchmarkCase bc : cases) without.add(measure(c, bc, repeats));
            c.rollback();                                   // indexes come back

            for (int i = 0; i < cases.size(); i++) out.add(new BenchmarkResult(cases.get(i), withIdx.get(i), without.get(i)));
            return out;
        } catch (SQLException e) {
            throw DbErrors.wrap(e);
        }
    }

    private static final Pattern EXEC = Pattern.compile("Execution Time: ([0-9.]+) ms");
    private static final Pattern PLAN = Pattern.compile("Planning Time: ([0-9.]+) ms");
    private static final Pattern COST = Pattern.compile("^(.*?)\\s+\\(cost=[0-9.]+\\.\\.([0-9.]+)");

    private static Plan measure(Connection c, BenchmarkCase bc, int repeats) throws SQLException {
        List<Plan> runs = new ArrayList<>();
        for (int r = 0; r < Math.max(1, repeats); r++) {
            StringBuilder text = new StringBuilder();
            try (var ps = Database.prepare(c, "EXPLAIN (ANALYZE, BUFFERS) " + bc.sql(), bc.params());
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) text.append(rs.getString(1)).append('\n');
            }
            runs.add(parse(text.toString()));
        }
        runs.sort((a, b) -> Double.compare(a.executionMs(), b.executionMs()));
        return runs.get(runs.size() / 2);
    }

    static Plan parse(String text) {
        double exec = find(EXEC, text);
        double plan = find(PLAN, text);
        String first = text.lines().findFirst().orElse("");
        Matcher m = COST.matcher(first);
        double cost = 0;
        String node = first.strip();
        if (m.find()) {
            node = m.group(1).replace("->", "").strip();
            cost = Double.parseDouble(m.group(2));
        }
        // the most informative node is the deepest scan on the log table
        String scan = text.lines().filter(l -> l.contains("on ilan_goruntulenme_log"))
                .map(l -> l.replaceAll("\\s+\\(cost.*", "").replace("->", "").strip())
                .findFirst().orElse(node);
        return new Plan(exec, plan, cost, scan, text);
    }

    private static double find(Pattern p, String text) {
        Matcher m = p.matcher(text);
        return m.find() ? Double.parseDouble(m.group(1)) : 0;
    }

    /** CSV of a benchmark (for the final report). */
    public static String toCsv(List<BenchmarkResult> results) {
        StringBuilder sb = new StringBuilder("sorgu;indeksli_ms;indekssiz_ms;hizlanma_x;indeksli_maliyet;indekssiz_maliyet;indeksli_plan;indekssiz_plan\n");
        for (BenchmarkResult r : results) {
            sb.append(String.join(";", Arrays.asList(r.c().name(),
                    String.format(java.util.Locale.ROOT, "%.3f", r.indexed().executionMs()),
                    String.format(java.util.Locale.ROOT, "%.3f", r.noIndex().executionMs()),
                    String.format(java.util.Locale.ROOT, "%.1f", r.speedup()),
                    String.format(java.util.Locale.ROOT, "%.2f", r.indexed().totalCost()),
                    String.format(java.util.Locale.ROOT, "%.2f", r.noIndex().totalCost()),
                    r.indexed().topNode(), r.noIndex().topNode()))).append('\n');
        }
        return sb.toString();
    }
}
