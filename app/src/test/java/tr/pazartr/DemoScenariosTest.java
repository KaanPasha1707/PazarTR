package tr.pazartr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import tr.pazartr.db.Database;
import tr.pazartr.service.RaceDemo;
import tr.pazartr.ui.console.DemoScenarios;
import tr.pazartr.ui.console.DemoScenarios.Scenario;
import tr.pazartr.ui.console.SqlScript;
import tr.pazartr.ui.console.SqlSession;

/**
 * The demo itself is tested: every ready-made query of the SQL console runs on the real seeded
 * database and gives the expected result (the "D" rules must fail with their own message), the
 * two-window locking steps really block, and the 4-buyer race on the demo data gives one winner.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DemoScenariosTest {

    private Database db;

    @BeforeAll
    void seed() {
        db = TestDb.seeded();
    }

    private long count(String sql) {
        return ((Number) db.table(sql).scalar()).longValue();
    }

    @Test
    void scriptSplitterHandlesQuotesDollarBodiesAndGset() {
        List<SqlScript.Unit> u = SqlScript.parse("""
                \\dt
                SELECT 'a;b' AS x;  -- comment ; here
                DO $$ BEGIN PERFORM 1; END $$;
                SELECT 1 AS v \\gset
                SELECT :v::int;
                """);
        assertEquals(5, u.size(), u.toString());
        assertEquals(SqlScript.Kind.META, u.get(0).kind());
        assertTrue(u.get(2).text().contains("PERFORM 1; END"));
        assertTrue(u.get(3).gset());
    }

    @Test
    void lockingListingIsOnSaleAndUntouched() {
        assertEquals("Yayinda", db.table("SELECT durum FROM ilan WHERE ilanid = (SELECT min(i.ilanid) FROM ilan i "
                + "JOIN ikinci_el_ilani e USING (ilanid) WHERE e.paramguvendeaktifmi "
                + "AND NOT EXISTS (SELECT 1 FROM siparis s WHERE s.ilanid = i.ilanid) "
                + "AND NOT EXISTS (SELECT 1 FROM favori_listesi f WHERE f.ilanid = i.ilanid))").scalar());
    }

    @Test
    void everyConsoleScenarioGivesTheExpectedResult() throws Exception {
        List<String> failures = new ArrayList<>();
        try (SqlSession s = new SqlSession(db)) {
            for (Scenario sc : DemoScenarios.all()) {
                if (sc.window() != 0) continue;            // the two-window steps are tested below
                List<SqlSession.Output> out = new ArrayList<>();
                SqlSession.Result r = s.run(sc.sql(), out::add);
                if (!sc.expect().matches(r)) failures.add(sc.title() + " -> " + r + " " + out);
                if (s.tx() != SqlSession.Tx.IDLE) failures.add(sc.title() + " left a transaction open: " + s.tx());
            }
        }
        assertTrue(failures.isEmpty(), String.join("\n", failures));
        // nothing the scripts did may stay behind
        assertEquals(3, count("SELECT count(*) FROM pg_indexes WHERE indexname LIKE 'ix_log_%'"));
        assertEquals(0, count("SELECT count(*) FROM ilan WHERE baslik = 'Alt tablosuz ilan'"));
        assertEquals(0, count("SELECT count(*) FROM kullanici_cuzdan WHERE bakiye < 0"));
    }

    @Test
    void twoConsolesShowTheRowLock() throws Exception {
        List<Scenario> steps = DemoScenarios.all().stream().filter(s -> s.window() != 0
                || s.title().startsWith("C7")).toList();
        Scenario lock1 = steps.get(0);
        Scenario lock2 = steps.get(1);
        Scenario sell1 = steps.get(2);
        Scenario end2 = steps.get(3);
        Scenario cleanup = steps.get(4);
        try (SqlSession w1 = new SqlSession(db); SqlSession w2 = new SqlSession(db)) {
            assertTrue(w1.run(lock1.sql(), o -> { }).ok());
            assertEquals(SqlSession.Tx.OPEN, w1.tx());
            List<SqlSession.Output> w2out = new ArrayList<>();
            CompletableFuture<SqlSession.Result> waiting = CompletableFuture.supplyAsync(() -> w2.run(lock2.sql(), w2out::add));
            Thread.sleep(1500);
            assertFalse(waiting.isDone(), "window 2 must wait for the lock");
            assertTrue(w1.run(sell1.sql(), o -> { }).ok());
            SqlSession.Result r2 = waiting.get(20, TimeUnit.SECONDS);
            assertTrue(r2.ok());
            Object seen = w2out.stream().filter(o -> o.table() != null).findFirst().orElseThrow().table().get(0, "durum");
            assertEquals("Satildi", seen, "after the COMMIT window 2 sees the new status");
            assertTrue(w2.run(end2.sql(), o -> { }).ok());
            assertTrue(w1.run(cleanup.sql(), o -> { }).ok());
        }
        lockingListingIsOnSaleAndUntouched();
    }

    @Test
    void everyViewHasRows() {
        for (String v : List.of("v_kategori_agaci", "v_ilan_vitrini", "v_siparis_ozet", "v_escrow_bekleyen",
                "v_cuzdan_ozet", "v_magaza_performans")) {
            assertTrue(count("SELECT count(*) FROM " + v) > 0, v + " is empty");
        }
        // the escrow view agrees with the base tables
        assertEquals(count("SELECT count(*) FROM havuz_hesabi WHERE durum = 'Blokede'"),
                count("SELECT count(*) FROM v_escrow_bekleyen"));
    }

    /** Real logins of db/06_roles.sql: what each database user may and may not do. */
    @Test
    void roleLoginsHaveExactlyTheirRights() {
        Database customer = db.as("pazartr_musteri", "pazartr");
        Database analyst = db.as("pazartr_analist", "pazartr");
        Database admin = db.as("pazartr_yonetici", "pazartr");

        assertTrue(((Number) customer.table("SELECT count(*) FROM ilan").scalar()).longValue() > 0);
        assertEquals("42501", sqlState(() -> customer.update("UPDATE kategori SET kategoriadi = kategoriadi WHERE kategoriid = 1")));
        assertEquals("42501", sqlState(() -> customer.update("DELETE FROM cuzdan_hareketi WHERE hareketid = -1")));
        assertEquals("42501", sqlState(() -> customer.table("SELECT * FROM v_cuzdan_ozet")));

        assertTrue(((Number) analyst.table("SELECT count(*) FROM v_siparis_ozet").scalar()).longValue() > 0);
        assertEquals("42501", sqlState(() -> analyst.table("SELECT sifrehash FROM kullanici")));
        assertEquals("42501", sqlState(() -> analyst.update("DELETE FROM favori_listesi WHERE ilanid = -1")));

        // admin may change categories and drop indexes (inside a transaction that is rolled back)
        admin.tx(c -> {
            Database.execute(c, "UPDATE kategori SET kategoriadi = kategoriadi WHERE kategoriid = 1");
            Database.execute(c, "DROP INDEX ix_log_zaman");
            c.rollback();
            return null;
        });
        assertEquals(3, count("SELECT count(*) FROM pg_indexes WHERE indexname LIKE 'ix_log_%'"));
    }

    private static String sqlState(Runnable r) {
        try {
            r.run();
            return "no error";
        } catch (tr.pazartr.db.DbErrors.DataException e) {
            return e.sqlState();
        }
    }

    @Test
    void raceDemoOnTheDemoDataHasExactlyOneWinner() throws Exception {
        RaceDemo.Report r = RaceDemo.run(db, s -> { });
        assertEquals(4, r.buyers().size());
        assertEquals(1, r.winners());
        for (RaceDemo.Buyer b : r.buyers()) {
            if (b.won()) assertEquals(b.before().subtract(RaceDemo.PRICE), b.after());
            else assertEquals(b.before(), b.after());
        }
        assertEquals("Pasif", db.table("SELECT durum FROM ilan WHERE ilanid = ?", r.ilanId()).scalar());
        assertEquals("Iptal", db.table("SELECT siparisdurumu FROM siparis WHERE siparisid = ?", r.orderId()).scalar());
    }
}
