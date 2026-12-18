package tr.pazartr.service;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import tr.pazartr.db.Database;
import tr.pazartr.db.TableData;
import tr.pazartr.service.Models.IkinciElDetails;
import tr.pazartr.service.Models.IlanTipi;
import tr.pazartr.service.Models.NewListing;

/**
 * Live version of the "4 buyers, 1 listing" test, run on the demo database from the control panel.
 *
 * <p>The store account puts a 1,000 TL listing on sale. Four real users press "Param Güvende ile Al"
 * at the same moment: four threads call {@link OrderService#purchase} (the real application code,
 * each in its own transaction). PostgreSQL's row lock ({@code SELECT … FOR UPDATE}) lets exactly one
 * of them buy it; the other three are rejected and keep their money. Afterwards the admin refund
 * transaction gives the winner the money back and the test listing is taken off sale.
 */
public final class RaceDemo {

    public static final BigDecimal PRICE = new BigDecimal("1000");

    public record Buyer(int id, String email, boolean won, String message, BigDecimal before, BigDecimal after) {
    }

    public record Report(int ilanId, String title, List<Buyer> buyers, int winners, Integer orderId) {
    }

    private RaceDemo() {
    }

    public static Report run(Database db, Consumer<String> log) throws Exception {
        ListingService listings = new ListingService(db);
        OrderService orders = new OrderService(db);
        AccountService account = new AccountService(db);

        int seller = ((Number) db.table("SELECT kullaniciid FROM kullanici WHERE email = 'demo.magaza@pazartr.com'")
                .scalar()).intValue();
        String title = "Eşzamanlılık testi " + LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
        int ilan = listings.create(seller, new NewListing(IlanTipi.IkinciEl, 31, title,
                "Kontrol panelindeki eşzamanlılık gösterisi için otomatik oluşturuldu.", PRICE, null,
                new IkinciElDetails("IkinciEl", false, BigDecimal.ONE, true), List.of()));
        log.accept("1) demo.magaza " + PRICE + " TL'lik bir ilan açtı: #" + ilan + " \"" + title + "\"");

        TableData t = db.table("""
                SELECT k.kullaniciid, k.email FROM kullanici k JOIN kullanici_cuzdan c USING (kullaniciid)
                WHERE k.rol = 'Bireysel' AND c.bakiye >= ? AND k.email NOT LIKE 'demo.%%'
                ORDER BY k.kullaniciid LIMIT 4
                """.replace("%%", "%"), PRICE);
        List<int[]> ids = new ArrayList<>();
        List<String> emails = new ArrayList<>();
        List<BigDecimal> before = new ArrayList<>();
        for (Object[] r : t.rows()) {
            int id = ((Number) r[0]).intValue();
            ids.add(new int[] {id});
            emails.add((String) r[1]);
            before.add(account.balance(id));
        }
        log.accept("2) Bakiyesi yeten 4 kullanıcı seçildi: " + String.join(", ", emails));

        ExecutorService pool = Executors.newFixedThreadPool(ids.size());
        List<Future<Integer>> futures = new ArrayList<>();
        try (Connection holder = db.connect(); Statement st = holder.createStatement()) {
            // hold the row lock so all four buyers are really waiting at the same time, then release
            holder.setAutoCommit(false);
            st.execute("SELECT 1 FROM ilan WHERE ilanid = " + ilan + " FOR UPDATE");
            CountDownLatch go = new CountDownLatch(1);
            for (int[] b : ids) {
                futures.add(pool.submit(() -> {
                    go.await();
                    return orders.purchase(b[0], ilan, "Kargo");
                }));
            }
            go.countDown();
            log.accept("3) 4 alıcı aynı anda \"Param Güvende ile Al\" dedi; hepsi ilan satırının kilidini bekliyor…");
            Thread.sleep(800);
            holder.commit();
            log.accept("4) Kilit bırakıldı: PostgreSQL alıcıları sırayla içeri alıyor.");
        }

        List<String> messages = new ArrayList<>();
        Integer orderId = null;
        int winners = 0;
        for (Future<Integer> f : futures) {
            try {
                orderId = f.get(60, TimeUnit.SECONDS);
                messages.add("KAZANDI: sipariş #" + orderId);
                winners++;
            } catch (java.util.concurrent.ExecutionException e) {
                messages.add("Reddedildi: " + e.getCause().getMessage());
            }
        }
        pool.shutdown();

        List<Buyer> buyers = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            int id = ids.get(i)[0];
            buyers.add(new Buyer(id, emails.get(i), messages.get(i).startsWith("KAZANDI"), messages.get(i),
                    before.get(i), account.balance(id)));
        }
        log.accept("5) Sonuç: " + winners + " alıcı kazandı, " + (ids.size() - winners) + " alıcı reddedildi.");

        if (orderId != null) {
            orders.refund(orderId);
            log.accept("6) Temizlik: yönetici iadesi yapıldı (sipariş #" + orderId + " → Iptal, para alıcıya döndü).");
        }
        try {
            listings.deactivate(seller, ilan);
            log.accept("7) Test ilanı yayından kaldırıldı (Pasif). Sipariş ve para hareketleri finansal kayıt "
                    + "oldukları için silinmez; F1/F2 sorgularında görünürler.");
        } catch (RuntimeException e) {
            log.accept("7) Test ilanı pasife alınamadı: " + e.getMessage());
        }
        return new Report(ilan, title, buyers, winners, orderId);
    }
}
