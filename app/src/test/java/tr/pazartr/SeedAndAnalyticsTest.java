package tr.pazartr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import tr.pazartr.db.Database;
import tr.pazartr.db.TableData;
import tr.pazartr.service.AccountService;
import tr.pazartr.service.AnalyticsService;
import tr.pazartr.service.AnalyticsService.BenchmarkResult;
import tr.pazartr.service.AnalyticsService.ViewerFilter;
import tr.pazartr.service.AuthService;
import tr.pazartr.service.FavoriteService;
import tr.pazartr.service.ListingDetailService;
import tr.pazartr.service.MessageService;
import tr.pazartr.service.Models.CurrentUser;
import tr.pazartr.service.NotificationService;
import tr.pazartr.service.OrderService;
import tr.pazartr.service.SearchService;
import tr.pazartr.service.SearchService.Criteria;
import tr.pazartr.service.StatsService;

/**
 * Workflow B (Kaan): loads the bundled data set (seed/bundle, made by seed/generate.py) with COPY
 * into a fresh database with all constraints and triggers active, exactly as the app does, then
 * exercises every read-side service and analytic query, plus the index benchmark.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SeedAndAnalyticsTest {

    private Database db;

    @BeforeAll
    void seed() {
        db = TestDb.seeded();
    }

    @Test
    void timestampsAreShiftedToNow() {
        // the bundle was generated on a fixed day; the loader moves it so "last 24 h / 30 days" have data
        assertEquals(1, count("""
                SELECT count(*) FROM (SELECT max(goruntulenmezamani) AS m FROM ilan_goruntulenme_log) x
                WHERE x.m BETWEEN now() - interval '2 days' AND now() + interval '1 minute'"""));
        assertTrue(count("SELECT count(*) FROM ilan_goruntulenme_log WHERE goruntulenmezamani >= now() - interval '1 day'") > 100);
        assertEquals(0, count("SELECT count(*) FROM siparis WHERE siparistarihi > now() + interval '1 minute'"));
        assertEquals(0, count("SELECT count(*) FROM magaza WHERE acilistarihi > current_date"));
    }

    private long count(String sql) {
        return ((Number) db.table(sql).scalar()).longValue();
    }

    @Test
    void seedIsLargeAndConsistent() {
        assertTrue(count("SELECT count(*) FROM ilan_goruntulenme_log") >= 250_000);
        // wallet balance == sum of its movements
        assertEquals(0, count("""
                SELECT count(*) FROM kullanici_cuzdan c
                WHERE c.bakiye <> coalesce((SELECT sum(CASE WHEN h.harekettipi = 'Bloke' THEN -h.tutar ELSE h.tutar END)
                                            FROM cuzdan_hareketi h WHERE h.cuzdanid = c.cuzdanid), 0)"""));
        // every order has exactly its escrow row and a Bloke movement; sold listings match active orders
        assertEquals(0, count("SELECT count(*) FROM siparis s WHERE NOT EXISTS (SELECT 1 FROM havuz_hesabi h WHERE h.siparisid = s.siparisid)"));
        assertEquals(0, count("SELECT count(*) FROM siparis s WHERE NOT EXISTS (SELECT 1 FROM cuzdan_hareketi h WHERE h.siparisid = s.siparisid AND h.harekettipi = 'Bloke')"));
        assertEquals(0, count("""
                SELECT count(*) FROM siparis s JOIN ilan i ON i.ilanid = s.ilanid
                WHERE s.siparisdurumu <> 'Iptal' AND i.durum <> 'Satildi'"""));
        // price history chains end at the current price
        assertEquals(0, count("""
                SELECT count(*) FROM ilan i JOIN LATERAL (SELECT yenifiyat FROM fiyat_gecmisi g WHERE g.ilanid = i.ilanid
                                                         ORDER BY degisimtarihi DESC LIMIT 1) g ON true
                WHERE g.yenifiyat <> i.fiyat"""));
        assertEquals(0, count("SELECT count(*) FROM ilan_goruntulenme_log l JOIN ilan i USING (ilanid) WHERE l.kullaniciid = i.kullaniciid"));
        // all order states are present (so every menu has data to show)
        assertEquals(5, count("SELECT count(DISTINCT siparisdurumu) FROM siparis"));
    }

    @Test
    void demoAccountsWork() {
        CurrentUser buyer = new AuthService(db).login("demo.alici@pazartr.com", "Pazar123!");
        assertTrue(new AccountService(db).balance(buyer.id()).compareTo(new BigDecimal("100000")) > 0);
        assertFalse(new OrderService(db).myOrders(buyer.id()).isEmpty());
        assertFalse(new FavoriteService(db).list(buyer.id()).isEmpty());
        assertFalse(new NotificationService(db).list(buyer.id(), false).isEmpty());
        new MessageService(db).conversations(buyer.id());
        CurrentUser store = new AuthService(db).login("demo.magaza@pazartr.com", "Pazar123!");
        StatsService stats = new StatsService(db);
        assertEquals(1, stats.scorecard(store.id()).size());
        assertFalse(stats.perListing(store.id()).isEmpty());
        stats.monthlyRevenue(store.id());
    }

    @Test
    void searchAndDetailLogView() {
        SearchService s = new SearchService(db);
        TableData all = s.search(new Criteria(null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, SearchService.Sort.PRICE_ASC, 50));
        assertEquals(50, all.size());
        TableData cars = s.search(new Criteria(1, null, null, null, null, null, new BigDecimal("2000000"), null, null,
                2015, 150_000, null, null, null, null, null, null, null, SearchService.Sort.NEWEST, 500));
        assertFalse(cars.isEmpty());
        TableData flats = s.search(new Criteria(20, null, "İstanbul", null, null, null, null, null, null, null, null,
                null, null, "Satilik", 80, "3+1", null, null, null, 500));
        flats.rows().forEach(r -> assertEquals("İstanbul", r[4]));

        CurrentUser buyer = new AuthService(db).login("demo.alici@pazartr.com", "Pazar123!");
        int ilan = ((Number) all.rows().get(0)[0]).intValue();
        long before = count("SELECT count(*) FROM ilan_goruntulenme_log WHERE ilanid = " + ilan);
        var d = new ListingDetailService(db).open(buyer.id(), ilan, true, "Masaustu");
        assertEquals(ilan, d.ilanId());
        assertEquals(before + 1, count("SELECT count(*) FROM ilan_goruntulenme_log WHERE ilanid = " + ilan));
    }

    @Test
    void allAnalyticQueriesRun() {
        AnalyticsService a = new AnalyticsService(db);
        assertFalse(a.categorySales30d().isEmpty());
        assertFalse(a.opportunities().isEmpty());
        assertFalse(a.rankingInCategory(3).isEmpty());
        assertFalse(a.storeScorecard().isEmpty());
        assertFalse(a.priceDropEffect().isEmpty());
        assertFalse(a.monthlyRevenue().isEmpty());
        assertFalse(a.conversion().isEmpty());
        int top = a.mostViewedListing();
        TableData v = a.viewers(top, ViewerFilter.none());
        assertFalse(v.isEmpty());
        String il = (String) v.rows().get(0)[2];
        TableData filtered = a.viewers(top, new ViewerFilter(il, null, null, "Mobil", null, null));
        filtered.rows().forEach(r -> assertEquals(il, r[2]));
        assertFalse(a.viewersByProvince(top, ViewerFilter.none()).isEmpty());
    }

    /** Builds the real Swing window for each role (not shown) and runs every panel's refresh(). */
    @Test
    void everyPanelLoadsForEveryRole() throws Exception {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless(), "no display");
        var ctx = new tr.pazartr.ui.AppContext(db, tr.pazartr.service.AddressCatalog.load());
        for (String[] login : new String[][] {{"demo.alici@pazartr.com", "Pazar123!"},
                {"demo.magaza@pazartr.com", "Pazar123!"}, {"admin@pazartr.com", "Admin123!"}}) {
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                var userCtx = ctx.forUser(ctx.auth.login(login[0], login[1]));
                var frame = new tr.pazartr.ui.MainFrame(userCtx);
                java.util.List<java.awt.Component> all = new java.util.ArrayList<>();
                collect(frame.getContentPane(), all);
                int n = 0;
                for (java.awt.Component c : all) {
                    if (c instanceof tr.pazartr.ui.Refreshable r) {
                        r.refresh();                   // throws on any SQL / mapping error
                        n++;
                    }
                }
                assertTrue(n >= 4, login[0] + " panels: " + n);
                frame.dispose();
            });
        }
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            var buyerCtx = ctx.forUser(ctx.auth.login("demo.alici@pazartr.com", "Pazar123!"));
            Integer any = (Integer) db.table("SELECT ilanid FROM ilan WHERE durum = 'Yayinda' LIMIT 1").scalar();
            var dlg = new tr.pazartr.ui.customer.ListingDetailDialog(new javax.swing.JPanel(), buyerCtx, any);
            assertTrue(dlg.isDisplayable());
            dlg.dispose();
        });
    }

    private static void collect(java.awt.Component c, java.util.List<java.awt.Component> out) {
        out.add(c);
        if (c instanceof java.awt.Container k) for (java.awt.Component ch : k.getComponents()) collect(ch, out);
    }

    @Test
    void indexBenchmarkShowsDifferenceAndRestoresIndexes() {
        AnalyticsService a = new AnalyticsService(db);
        List<BenchmarkResult> r = a.benchmark(1);
        assertEquals(5, r.size());
        for (BenchmarkResult b : r) {
            System.out.printf("%-60s idx %8.2f ms  no-idx %8.2f ms  x%.1f  [%s | %s]%n", b.c().name(),
                    b.indexed().executionMs(), b.noIndex().executionMs(), b.speedup(),
                    b.indexed().topNode(), b.noIndex().topNode());
            assertTrue(b.noIndex().topNode().contains("Seq Scan"), b.noIndex().topNode());
        }
        assertTrue(r.get(0).speedup() > 2, "viewer query should be much faster with the index");
        assertEquals(3, count("SELECT count(*) FROM pg_indexes WHERE indexname LIKE 'ix_log_%'"));
    }
}
