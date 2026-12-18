package tr.pazartr.service;

import static tr.pazartr.db.Database.execute;
import static tr.pazartr.db.Database.queryInt;

import java.math.BigDecimal;

import tr.pazartr.db.Database;
import tr.pazartr.db.TableData;
import tr.pazartr.service.Models.Address;

/** Menu 1.4 Cüzdan ve Hesap Yönetimi (Nuh, A5). */
public final class AccountService {

    private static final BigDecimal MAX_TOPUP = new BigDecimal("1000000");

    private final Database db;

    public AccountService(Database db) {
        this.db = db;
    }

    public BigDecimal balance(int userId) {
        return (BigDecimal) db.table("SELECT bakiye FROM kullanici_cuzdan WHERE kullaniciid = ?", userId).scalar();
    }

    /** Top-up (Transaction): balance += amount and a 'Yukleme' movement, both or neither. */
    public BigDecimal topUp(int userId, BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) throw new BusinessException("Tutar sıfırdan büyük olmalı.");
        if (amount.compareTo(MAX_TOPUP) > 0) throw new BusinessException("Tek seferde en fazla 1.000.000 TL yüklenebilir.");
        if (amount.scale() > 2) throw new BusinessException("Tutar en fazla 2 ondalık basamak içerebilir.");
        return db.tx(c -> {
            Integer cuzdanId = queryInt(c,
                    "UPDATE kullanici_cuzdan SET bakiye = bakiye + ? WHERE kullaniciid = ? RETURNING cuzdanid",
                    amount, userId);
            if (cuzdanId == null) throw new BusinessException("Cüzdan bulunamadı.");
            execute(c, "INSERT INTO cuzdan_hareketi (cuzdanid, siparisid, harekettipi, tutar) VALUES (?, NULL, 'Yukleme', ?)",
                    cuzdanId, amount);
            return (BigDecimal) Database.query(c, "SELECT bakiye FROM kullanici_cuzdan WHERE cuzdanid = ?", cuzdanId).scalar();
        });
    }

    /** Statement: every movement with its sign from this wallet's point of view. */
    public TableData statement(int userId) {
        return db.table("""
                SELECT h.hareketid AS "No", h.islemzamani AS "Zaman", h.harekettipi AS "Hareket",
                       CASE WHEN h.harekettipi = 'Bloke' THEN -h.tutar ELSE h.tutar END AS "Tutar (TL)",
                       h.siparisid AS "Sipariş", i.baslik AS "İlan"
                FROM cuzdan_hareketi h
                JOIN kullanici_cuzdan c ON c.cuzdanid = h.cuzdanid
                LEFT JOIN siparis s ON s.siparisid = h.siparisid
                LEFT JOIN ilan i ON i.ilanid = s.ilanid
                WHERE c.kullaniciid = ?
                ORDER BY h.islemzamani DESC, h.hareketid DESC
                """, userId);
    }

    public record Profile(String ad, String soyad, String email, String telefon, Address address) {
    }

    public Profile profile(int userId) {
        TableData t = db.table("""
                SELECT k.ad, k.soyad, k.email, k.telefon, a.il, a.ilce, a.mahalle, a.acikadres
                FROM kullanici k JOIN adres a ON a.adresid = k.adresid WHERE k.kullaniciid = ?
                """, userId);
        if (t.isEmpty()) throw new BusinessException("Kullanıcı bulunamadı.");
        Object[] r = t.rows().get(0);
        return new Profile((String) r[0], (String) r[1], (String) r[2], (String) r[3],
                new Address((String) r[4], (String) r[5], (String) r[6], (String) r[7]));
    }

    /**
     * Profile + address update (Transaction). The user's ADRES row may also be used by their
     * listings ("use my address"); those listings must keep their old location, so in that case
     * a new ADRES row is created for the user instead of overwriting the shared one.
     */
    public void updateProfile(int userId, String ad, String soyad, String telefon, Address a) {
        if (Models.blank(ad) || Models.blank(soyad)) throw new BusinessException("Ad ve soyad zorunludur.");
        if (telefon == null || !telefon.strip().matches("0?5\\d{9}"))
            throw new BusinessException("Telefon 05XXXXXXXXX biçiminde olmalı.");
        a.validate();
        db.tx(c -> {
            Integer adresId = queryInt(c, "SELECT adresid FROM kullanici WHERE kullaniciid = ? FOR UPDATE", userId);
            if (adresId == null) throw new BusinessException("Kullanıcı bulunamadı.");
            boolean shared = queryInt(c, "SELECT count(*)::int FROM ilan WHERE adresid = ?", adresId) > 0;
            if (shared) {
                int newId = queryInt(c,
                        "INSERT INTO adres (il, ilce, mahalle, acikadres) VALUES (?,?,?,?) RETURNING adresid",
                        a.il(), a.ilce(), a.mahalle(), a.acikAdres().strip());
                execute(c, "UPDATE kullanici SET adresid = ? WHERE kullaniciid = ?", newId, userId);
            } else {
                execute(c, "UPDATE adres SET il = ?, ilce = ?, mahalle = ?, acikadres = ? WHERE adresid = ?",
                        a.il(), a.ilce(), a.mahalle(), a.acikAdres().strip(), adresId);
            }
            execute(c, "UPDATE kullanici SET ad = ?, soyad = ?, telefon = ? WHERE kullaniciid = ?",
                    ad.strip(), soyad.strip(), telefon.strip(), userId);
            return null;
        });
    }
}
