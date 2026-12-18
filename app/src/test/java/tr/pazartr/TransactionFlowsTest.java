package tr.pazartr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static tr.pazartr.TestDb.balance;
import static tr.pazartr.TestDb.count;
import static tr.pazartr.TestDb.scalar;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import tr.pazartr.db.Database;
import tr.pazartr.db.DbErrors.DataException;
import tr.pazartr.service.AccountService;
import tr.pazartr.service.AuthService;
import tr.pazartr.service.BusinessException;
import tr.pazartr.service.ListingService;
import tr.pazartr.service.ListingService.DeleteResult;
import tr.pazartr.service.Models.CurrentUser;
import tr.pazartr.service.Models.Registration;
import tr.pazartr.service.Models.Rol;
import tr.pazartr.service.Models.StoreInfo;
import tr.pazartr.service.OrderService;

/**
 * Workflow A (Nuh): every transaction of report sections 2.2(2) and 4.
 * Customer flows run through the restricted customer login and the refund through the admin login,
 * exactly as the application connects, so a missing GRANT would fail these tests.
 */
class TransactionFlowsTest {

    private final Database db = TestDb.asCustomer();
    private final AuthService auth = new AuthService(db);
    private final AccountService account = new AccountService(db);
    private final OrderService orders = new OrderService(db);
    private final OrderService adminOrders = new OrderService(TestDb.asAdmin());
    private final ListingService listings = new ListingService(db);

    private static BigDecimal tl(String s) {
        return new BigDecimal(s);
    }

    // ---------------- 1.1 register / login ----------------

    @Test
    void registerCreatesAddressUserWalletAndLoginWorks() {
        CurrentUser u = TestDb.user("reg");
        assertEquals(0, balance(u.id()).signum());
        assertEquals(u.id(), auth.login(u.email(), "secret123").id());
        assertThrows(BusinessException.class, () -> auth.login(u.email(), "wrong"));
    }

    @Test
    void failedRegistrationRollsBackEverything() {
        CurrentUser u = TestDb.user("dup");
        long adresBefore = count("SELECT count(*) FROM adres");
        // same e-mail -> UNIQUE violation on KULLANICI after ADRES was inserted -> whole Tx rolled back
        DataException e = assertThrows(DataException.class, () -> auth.register(new Registration("X", "Y",
                u.email(), "05999999999", "secret123", TestDb.addr("Ankara"), Rol.Bireysel, null)));
        assertEquals("Bu e-posta adresi zaten kayıtlı.", e.getMessage());
        assertEquals(adresBefore, count("SELECT count(*) FROM adres"));
    }

    @Test
    void storeRegistrationCreatesMagazaRow() {
        CurrentUser m = auth.register(new Registration("Ayşe", "Yılmaz", "magaza1@test.com", "05321112233",
                "secret123", TestDb.addr("Bursa"), Rol.Magaza,
                new StoreInfo("Yılmaz Elektronik Ltd.", "1234567890", "Nilüfer", "Premium")));
        assertEquals(1, count("SELECT count(*) FROM magaza WHERE kullaniciid = ?", m.id()));
    }

    // ---------------- 1.4 wallet ----------------

    @Test
    void topUpUpdatesBalanceAndWritesMovement() {
        CurrentUser u = TestDb.user("wal");
        account.topUp(u.id(), tl("250.50"));
        account.topUp(u.id(), tl("100"));
        assertEquals(0, tl("350.50").compareTo(balance(u.id())));
        assertEquals(2, account.statement(u.id()).size());
        assertThrows(BusinessException.class, () -> account.topUp(u.id(), tl("-5")));
    }

    // ---------------- 2.2 purchase ----------------

    @Test
    void purchaseBlocksMoneyAndMarksListingSold() {
        CurrentUser seller = TestDb.user("sel");
        CurrentUser buyer = TestDb.user("buy");
        CurrentUser fan = TestDb.user("fan");
        int ilan = TestDb.ikinciEl(seller.id(), "1500");
        db.update("INSERT INTO favori_listesi (kullaniciid, ilanid) VALUES (?, ?)", fan.id(), ilan);
        account.topUp(buyer.id(), tl("2000"));

        int siparis = orders.purchase(buyer.id(), ilan, "Kargo");

        assertEquals(0, tl("500").compareTo(balance(buyer.id())));
        assertEquals("Satildi", scalar("SELECT durum FROM ilan WHERE ilanid = ?", ilan));
        assertEquals("Blokede", scalar("SELECT durum FROM havuz_hesabi WHERE siparisid = ?", siparis));
        assertEquals(1, count("SELECT count(*) FROM cuzdan_hareketi WHERE siparisid = ? AND harekettipi = 'Bloke'", siparis));
        assertEquals(1, count("SELECT count(*) FROM bildirim WHERE kullaniciid = ? AND bildirimtipi = 'IlanSatildi'", fan.id()));
    }

    @Test
    void purchaseWithInsufficientBalanceChangesNothing() {
        CurrentUser seller = TestDb.user("sel");
        CurrentUser buyer = TestDb.user("poor");
        int ilan = TestDb.ikinciEl(seller.id(), "1500");
        account.topUp(buyer.id(), tl("100"));

        assertThrows(BusinessException.class, () -> orders.purchase(buyer.id(), ilan, "Elden"));

        assertEquals(0, tl("100").compareTo(balance(buyer.id())));
        assertEquals("Yayinda", scalar("SELECT durum FROM ilan WHERE ilanid = ?", ilan));
        assertEquals(0, count("SELECT count(*) FROM siparis WHERE ilanid = ?", ilan));
    }

    @Test
    void purchaseRulesOwnListingAndNonSecondHand() {
        CurrentUser seller = TestDb.user("sel");
        account.topUp(seller.id(), tl("10000"));
        int own = TestDb.ikinciEl(seller.id(), "100");
        assertThrows(BusinessException.class, () -> orders.purchase(seller.id(), own, "Kargo"));
        CurrentUser buyer = TestDb.user("buy");
        account.topUp(buyer.id(), tl("1000000"));
        int car = TestDb.vasita(seller.id(), "500000");
        assertThrows(BusinessException.class, () -> orders.purchase(buyer.id(), car, "Kargo"));
    }

    /** Two buyers at the same moment: the row lock lets exactly one of them win. */
    @Test
    void concurrentBuyersOnlyOneSucceeds() throws Exception {
        CurrentUser seller = TestDb.user("sel");
        int ilan = TestDb.ikinciEl(seller.id(), "1000");
        List<CurrentUser> buyers = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            CurrentUser b = TestDb.user("race");
            account.topUp(b.id(), tl("1000"));
            buyers.add(b);
        }

        ExecutorService pool = Executors.newFixedThreadPool(buyers.size());
        List<Future<Integer>> results = new ArrayList<>();
        // Hold the listing lock so every buyer is guaranteed to be waiting on it, then release.
        try (Connection holder = db.connect(); Statement st = holder.createStatement()) {
            holder.setAutoCommit(false);
            st.execute("SELECT 1 FROM ilan WHERE ilanid = " + ilan + " FOR UPDATE");
            CountDownLatch go = new CountDownLatch(1);
            for (CurrentUser b : buyers) {
                results.add(pool.submit(() -> {
                    go.await();
                    return orders.purchase(b.id(), ilan, "Kargo");
                }));
            }
            go.countDown();
            Thread.sleep(500);              // all buyers now block on the lock
            holder.commit();
        }

        int ok = 0;
        int rejected = 0;
        for (Future<Integer> f : results) {
            try {
                f.get(30, TimeUnit.SECONDS);
                ok++;
            } catch (java.util.concurrent.ExecutionException e) {
                assertTrue(e.getCause() instanceof BusinessException, e.getCause().toString());
                rejected++;
            }
        }
        pool.shutdown();
        assertEquals(1, ok);
        assertEquals(buyers.size() - 1, rejected);
        assertEquals(1, count("SELECT count(*) FROM siparis WHERE ilanid = ?", ilan));
        // losers keep their money
        long untouched = buyers.stream().filter(b -> balance(b.id()).compareTo(tl("1000")) == 0).count();
        assertEquals(buyers.size() - 1, untouched);
    }

    // ---------------- 3.3 ship + 2.3 confirm ----------------

    @Test
    void cargoFlowThenConfirmPaysSeller() {
        CurrentUser seller = TestDb.user("sel");
        CurrentUser buyer = TestDb.user("buy");
        int ilan = TestDb.ikinciEl(seller.id(), "800");
        account.topUp(buyer.id(), tl("800"));
        int s = orders.purchase(buyer.id(), ilan, "Kargo");

        assertThrows(BusinessException.class, () -> orders.confirmDelivery(buyer.id(), s)); // not shipped yet
        assertThrows(BusinessException.class, () -> orders.ship(buyer.id(), s, "Yurtiçi", "X1")); // not seller

        orders.ship(seller.id(), s, "Yurtiçi Kargo", "YK" + s);
        assertEquals("Kargolandi", scalar("SELECT siparisdurumu FROM siparis WHERE siparisid = ?", s));
        orders.updateCargoStatus(seller.id(), s, "DagitimaCikti");
        assertThrows(BusinessException.class, () -> orders.updateCargoStatus(seller.id(), s, "Yolda")); // backwards

        orders.confirmDelivery(buyer.id(), s);

        assertEquals(0, tl("800").compareTo(balance(seller.id())));
        assertEquals("Tamamlandi", scalar("SELECT siparisdurumu FROM siparis WHERE siparisid = ?", s));
        assertEquals("SaticiyaAktarildi", scalar("SELECT durum FROM havuz_hesabi WHERE siparisid = ?", s));
        assertEquals("TeslimEdildi", scalar("SELECT kargodurumu FROM kargo_takip WHERE siparisid = ?", s));
        assertThrows(BusinessException.class, () -> orders.confirmDelivery(buyer.id(), s)); // twice
        assertThrows(BusinessException.class, () -> adminOrders.refund(s));                       // after release
    }

    @Test
    void handDeliveryCanBeConfirmedDirectly() {
        CurrentUser seller = TestDb.user("sel");
        CurrentUser buyer = TestDb.user("buy");
        int ilan = TestDb.ikinciEl(seller.id(), "300");
        account.topUp(buyer.id(), tl("300"));
        int s = orders.purchase(buyer.id(), ilan, "Elden");
        assertThrows(BusinessException.class, () -> orders.ship(seller.id(), s, "Aras", "A1"));
        orders.confirmDelivery(buyer.id(), s);
        assertEquals(0, tl("300").compareTo(balance(seller.id())));
    }

    // ---------------- 4.2 refund ----------------

    @Test
    void refundReturnsMoneyAndRepublishesListing() {
        CurrentUser seller = TestDb.user("sel");
        CurrentUser buyer = TestDb.user("buy");
        int ilan = TestDb.ikinciEl(seller.id(), "450");
        account.topUp(buyer.id(), tl("450"));
        int s = orders.purchase(buyer.id(), ilan, "Kargo");

        adminOrders.refund(s);

        assertEquals(0, tl("450").compareTo(balance(buyer.id())));
        assertEquals("Iptal", scalar("SELECT siparisdurumu FROM siparis WHERE siparisid = ?", s));
        assertEquals("AliciyaIadeEdildi", scalar("SELECT durum FROM havuz_hesabi WHERE siparisid = ?", s));
        assertEquals("Yayinda", scalar("SELECT durum FROM ilan WHERE ilanid = ?", ilan));
        // the cancelled order no longer blocks a new one (partial unique index)
        int again = orders.purchase(buyer.id(), ilan, "Elden");
        assertTrue(again > s);
    }

    // ---------------- 3.2 listing management ----------------

    @Test
    void priceUpdateWritesHistoryAndNotifiesFavourites() {
        CurrentUser seller = TestDb.user("sel");
        CurrentUser fan = TestDb.user("fan");
        int ilan = TestDb.emlak(seller.id(), "3000000");
        db.update("INSERT INTO favori_listesi (kullaniciid, ilanid) VALUES (?, ?)", fan.id(), ilan);

        listings.updatePrice(seller.id(), ilan, tl("2750000"));

        assertEquals(1, count("SELECT count(*) FROM fiyat_gecmisi WHERE ilanid = ? AND eskifiyat = 3000000 AND yenifiyat = 2750000", ilan));
        String msg = (String) scalar("SELECT mesaj FROM bildirim WHERE kullaniciid = ? AND bildirimtipi = 'FiyatDegisti'", fan.id());
        assertTrue(msg.contains("düştü"), msg);
        assertThrows(BusinessException.class, () -> listings.updatePrice(seller.id(), ilan, tl("2750000")));

        listings.deactivate(seller.id(), ilan);
        assertEquals(1, count("SELECT count(*) FROM bildirim WHERE kullaniciid = ? AND bildirimtipi = 'IlanYayindanKalkti'", fan.id()));
        listings.republish(seller.id(), ilan);
        listings.markSold(seller.id(), ilan);
        assertThrows(BusinessException.class, () -> listings.updatePrice(seller.id(), ilan, tl("1")));
    }

    @Test
    void deleteCascadesWithoutOrdersButPassivatesWithOrders() {
        CurrentUser seller = TestDb.user("sel");
        CurrentUser buyer = TestDb.user("buy");
        int free = TestDb.ikinciEl(seller.id(), "100");
        db.update("INSERT INTO ilan_goruntulenme_log (ilanid, kullaniciid, cihaztipi) VALUES (?, ?, 'Mobil')", free, buyer.id());
        assertEquals(DeleteResult.DELETED, listings.delete(seller.id(), free));
        assertEquals(0, count("SELECT count(*) FROM ilan_fotograf WHERE ilanid = ?", free));
        assertEquals(0, count("SELECT count(*) FROM ilan_goruntulenme_log WHERE ilanid = ?", free));

        int sold = TestDb.ikinciEl(seller.id(), "100");
        account.topUp(buyer.id(), tl("100"));
        int s = orders.purchase(buyer.id(), sold, "Elden");
        assertEquals(DeleteResult.KEPT_SOLD, listings.delete(seller.id(), sold));
        adminOrders.refund(s);                                   // back to Yayinda, but it has order history
        assertEquals(DeleteResult.PASSIVATED, listings.delete(seller.id(), sold));
        assertEquals("Pasif", scalar("SELECT durum FROM ilan WHERE ilanid = ?", sold));
    }
}
