package tr.pazartr.service;

import static tr.pazartr.db.Database.execute;

import tr.pazartr.db.Database;
import tr.pazartr.db.TableData;

/** Admin 4.1 İlan ve Kategori Denetim (Nuh, A11). Escrow/refund live in {@link OrderService}. */
public final class AdminService {

    private final Database db;

    public AdminService(Database db) {
        this.db = db;
    }

    /** Listings for moderation, newest first; filter by text in title/seller and by status. */
    public TableData listings(String text, String durum, int limit) {
        String like = "%" + (text == null ? "" : text.strip()) + "%";
        return db.table("""
                SELECT i.ilanid AS "İlan No", i.baslik AS "Başlık", i.ilantipi AS "Tip", k.kategoriadi AS "Kategori",
                       i.fiyat AS "Fiyat", i.durum AS "Durum", u.ad || ' ' || u.soyad AS "Satıcı", u.email AS "E-posta",
                       a.il AS "İl", i.olusturmatarihi AS "Oluşturma"
                FROM ilan i
                JOIN kullanici u ON u.kullaniciid = i.kullaniciid
                JOIN kategori k  ON k.kategoriid = i.kategoriid
                JOIN adres a     ON a.adresid = i.adresid
                WHERE (i.baslik ILIKE ? OR u.email ILIKE ? OR (u.ad || ' ' || u.soyad) ILIKE ?)
                  AND (?::ilan_durum IS NULL OR i.durum = ?::ilan_durum)
                ORDER BY i.olusturmatarihi DESC
                LIMIT ?
                """, like, like, like, durum, durum, limit);
    }

    /** Removes a listing that breaks the rules (Yayinda -> Pasif; favouriters are notified by trigger). */
    public void takeDown(int ilanId) {
        db.tx(c -> {
            Object durum = Database.query(c, "SELECT durum FROM ilan WHERE ilanid = ? FOR UPDATE", ilanId).scalar();
            if (durum == null) throw new BusinessException("İlan bulunamadı.");
            if (!"Yayinda".equals(durum)) throw new BusinessException("İlan zaten yayında değil (" + durum + ").");
            execute(c, "UPDATE ilan SET durum = 'Pasif' WHERE ilanid = ?", ilanId);
            return null;
        });
    }
}
