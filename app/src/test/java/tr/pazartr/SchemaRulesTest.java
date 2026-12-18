package tr.pazartr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static tr.pazartr.TestDb.count;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import tr.pazartr.db.Database;
import tr.pazartr.db.DbErrors.DataException;
import tr.pazartr.service.AccountService;
import tr.pazartr.service.Models.CurrentUser;
import tr.pazartr.service.OrderService;

/** Constraints and triggers of db/01_schema.sql + db/02_triggers.sql, hit directly with SQL. */
class SchemaRulesTest {

    private final Database db = TestDb.get();

    @Test
    void specializationIsDisjoint() {
        CurrentUser u = TestDb.user("sch");
        int car = TestDb.vasita(u.id(), "100000");
        DataException e = assertThrows(DataException.class, () -> db.update(
                "INSERT INTO emlak_ilani (ilanid, islemtipi, metrekarenet, odasayisi, binayasi, bulundugukat, isitmatipi) "
                        + "VALUES (?, 'Satilik', 100, '2+1', 3, '1', 'Kombi')", car));
        assertTrue(e.getMessage().contains("eklenemez"), e.getMessage());
        assertThrows(DataException.class, () -> db.update("UPDATE ilan SET ilantipi = 'Emlak' WHERE ilanid = ?", car));
    }

    @Test
    void specializationIsTotalAtCommit() {
        CurrentUser u = TestDb.user("sch");
        Integer adres = (Integer) TestDb.scalar("SELECT adresid FROM kullanici WHERE kullaniciid = ?", u.id());
        DataException e = assertThrows(DataException.class, () -> db.tx(c -> Database.execute(c,
                "INSERT INTO ilan (kullaniciid, kategoriid, adresid, ilantipi, baslik, aciklama, fiyat) "
                        + "VALUES (?, 11, ?, 'Vasita', 'Alt tablosuz', 'x', 10)", u.id(), adres)));
        assertTrue(e.getMessage().contains("total"), e.getMessage());
        assertEquals(0, count("SELECT count(*) FROM ilan WHERE baslik = 'Alt tablosuz'"));
    }

    @Test
    void categoryCannotFormCycle() {
        assertThrows(DataException.class, () -> db.update("UPDATE kategori SET ustkategoriid = 11 WHERE kategoriid = 10"));
        assertThrows(DataException.class, () -> db.update("UPDATE kategori SET ustkategoriid = 10 WHERE kategoriid = 10"));
        // category with children / listings cannot be deleted (RESTRICT)
        assertThrows(DataException.class, () -> db.update("DELETE FROM kategori WHERE kategoriid = 1"));
    }

    @Test
    void ownerViewIsNotLogged() {
        CurrentUser owner = TestDb.user("own");
        CurrentUser other = TestDb.user("oth");
        int ilan = TestDb.ikinciEl(owner.id(), "50");
        db.update("INSERT INTO ilan_goruntulenme_log (ilanid, kullaniciid, cihaztipi) VALUES (?, ?, 'Mobil')", ilan, owner.id());
        db.update("INSERT INTO ilan_goruntulenme_log (ilanid, kullaniciid, cihaztipi) VALUES (?, ?, 'Tablet')", ilan, other.id());
        assertEquals(1, count("SELECT count(*) FROM ilan_goruntulenme_log WHERE ilanid = ?", ilan));
    }

    @Test
    void financialRecordsCannotBeDeletedAndUserWithHistoryIsProtected() {
        CurrentUser seller = TestDb.user("sel");
        CurrentUser buyer = TestDb.user("buy");
        int ilan = TestDb.ikinciEl(seller.id(), "20");
        new AccountService(db).topUp(buyer.id(), new BigDecimal("20"));
        int s = new OrderService(db).purchase(buyer.id(), ilan, "Elden");
        for (String t : new String[] {"siparis", "havuz_hesabi", "cuzdan_hareketi"}) {
            DataException e = assertThrows(DataException.class,
                    () -> db.update("DELETE FROM " + t + " WHERE siparisid = ?", s));
            assertTrue(e.getMessage().contains("silinemez"), e.getMessage());
        }
        assertThrows(DataException.class, () -> db.update("DELETE FROM kullanici WHERE kullaniciid = ?", buyer.id()));
        assertThrows(DataException.class, () -> db.update("DELETE FROM ilan WHERE ilanid = ?", ilan));
    }

    @Test
    void messageToSelfAndNegativeBalanceRejected() {
        CurrentUser u = TestDb.user("msg");
        int ilan = TestDb.ikinciEl(u.id(), "10");
        assertThrows(DataException.class, () -> db.update(
                "INSERT INTO mesaj (ilanid, gondericiid, aliciid, icerik) VALUES (?, ?, ?, 'selam')", ilan, u.id(), u.id()));
        DataException e = assertThrows(DataException.class,
                () -> db.update("UPDATE kullanici_cuzdan SET bakiye = -1 WHERE kullaniciid = ?", u.id()));
        assertEquals("Cüzdan bakiyesi yetersiz.", e.getMessage());
    }

    @Test
    void topUpMovementMustNotReferenceOrderAndOthersMust() {
        CurrentUser u = TestDb.user("mov");
        Integer cuzdan = (Integer) TestDb.scalar("SELECT cuzdanid FROM kullanici_cuzdan WHERE kullaniciid = ?", u.id());
        assertThrows(DataException.class, () -> db.update(
                "INSERT INTO cuzdan_hareketi (cuzdanid, siparisid, harekettipi, tutar) VALUES (?, NULL, 'Iade', 5)", cuzdan));
    }
}
