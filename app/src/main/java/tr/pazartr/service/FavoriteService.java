package tr.pazartr.service;

import tr.pazartr.db.Database;
import tr.pazartr.db.TableData;

/** Customer 2.4 Favorilerim (Kaan, B6). */
public final class FavoriteService {

    private final Database db;

    public FavoriteService(Database db) {
        this.db = db;
    }

    public void add(int userId, int ilanId) {
        Object owner = db.table("SELECT kullaniciid FROM ilan WHERE ilanid = ?", ilanId).scalar();
        if (owner == null) throw new BusinessException("İlan bulunamadı.");
        if (((Integer) owner) == userId) throw new BusinessException("Kendi ilanınızı favoriye ekleyemezsiniz.");
        db.update("INSERT INTO favori_listesi (kullaniciid, ilanid) VALUES (?, ?) ON CONFLICT DO NOTHING", userId, ilanId);
    }

    public void remove(int userId, int ilanId) {
        db.update("DELETE FROM favori_listesi WHERE kullaniciid = ? AND ilanid = ?", userId, ilanId);
    }

    public boolean isFavorite(int userId, int ilanId) {
        return db.table("SELECT 1 FROM favori_listesi WHERE kullaniciid = ? AND ilanid = ?", userId, ilanId).size() > 0;
    }

    /** Favourites with the price when added vs. now, so price changes are visible at a glance. */
    public TableData list(int userId) {
        return db.table("""
                SELECT i.ilanid AS "İlan No", i.baslik AS "Başlık", i.durum AS "Durum",
                       coalesce((SELECT g.eskifiyat FROM fiyat_gecmisi g
                                 WHERE g.ilanid = i.ilanid AND g.degisimtarihi >= f.eklenmetarihi
                                 ORDER BY g.degisimtarihi LIMIT 1), i.fiyat) AS "Eklerken Fiyat",
                       i.fiyat AS "Güncel Fiyat",
                       (SELECT count(*) FROM fiyat_gecmisi g WHERE g.ilanid = i.ilanid AND g.degisimtarihi >= f.eklenmetarihi)
                           AS "Fiyat Değişimi",
                       (SELECT max(g.degisimtarihi) FROM fiyat_gecmisi g WHERE g.ilanid = i.ilanid) AS "Son Değişim",
                       f.eklenmetarihi AS "Eklenme"
                FROM favori_listesi f JOIN ilan i ON i.ilanid = f.ilanid
                WHERE f.kullaniciid = ?
                ORDER BY f.eklenmetarihi DESC
                """, userId);
    }
}
