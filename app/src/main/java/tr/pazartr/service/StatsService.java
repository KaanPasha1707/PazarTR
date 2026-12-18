package tr.pazartr.service;

import tr.pazartr.db.Database;
import tr.pazartr.db.TableData;

/**
 * Seller 3.4 Mağaza Performansı (Kaan, B7). A sale is a Param Güvende order that was not cancelled;
 * revenue is its amount. Shipping time = order time -> cargo hand-over time.
 * The seller only sees viewer counts, never who the viewers are.
 */
public final class StatsService {

    private final Database db;

    public StatsService(Database db) {
        this.db = db;
    }

    public TableData scorecard(int sellerId) {
        return db.table("""
                SELECT count(s.siparisid) AS "Satış (Param Güvende)",
                       coalesce(sum(s.toplamtutar), 0) AS "Ciro (TL)",
                       count(s.siparisid) FILTER (WHERE s.siparisdurumu = 'Tamamlandi') AS "Tamamlanan",
                       round(avg(extract(epoch FROM k.gonderimtarihi - s.siparistarihi)) / 3600.0, 1)
                           AS "Ort. Kargolama (saat)",
                       (SELECT count(*) FROM ilan x WHERE x.kullaniciid = ? AND x.durum = 'Satildi'
                          AND x.ilantipi <> 'IkinciEl') AS "Platform Dışı Satış (Vasıta/Emlak)",
                       (SELECT count(*) FROM ilan x WHERE x.kullaniciid = ? AND x.durum = 'Yayinda') AS "Yayındaki İlan"
                FROM ilan i
                JOIN siparis s ON s.ilanid = i.ilanid AND s.siparisdurumu <> 'Iptal'
                LEFT JOIN kargo_takip k ON k.siparisid = s.siparisid
                WHERE i.kullaniciid = ?
                """, sellerId, sellerId, sellerId);
    }

    public TableData perListing(int sellerId) {
        return db.table("""
                SELECT i.ilanid AS "İlan No", i.baslik AS "Başlık", i.durum AS "Durum", i.fiyat AS "Fiyat",
                       coalesce(g.kisi, 0) AS "Görüntüleyen Kişi", coalesce(g.toplam, 0) AS "Toplam Görüntüleme",
                       coalesce(f.sayi, 0) AS "Favori"
                FROM ilan i
                LEFT JOIN (SELECT ilanid, count(DISTINCT kullaniciid) AS kisi, count(*) AS toplam
                           FROM ilan_goruntulenme_log GROUP BY ilanid) g ON g.ilanid = i.ilanid
                LEFT JOIN (SELECT ilanid, count(*) AS sayi FROM favori_listesi GROUP BY ilanid) f ON f.ilanid = i.ilanid
                WHERE i.kullaniciid = ?
                ORDER BY "Görüntüleyen Kişi" DESC
                """, sellerId);
    }

    public TableData monthlyRevenue(int sellerId) {
        return db.table("""
                SELECT to_char(date_trunc('month', s.siparistarihi), 'YYYY-MM') AS "Ay",
                       count(*) AS "Satış", sum(s.toplamtutar) AS "Ciro (TL)"
                FROM siparis s JOIN ilan i ON i.ilanid = s.ilanid
                WHERE i.kullaniciid = ? AND s.siparisdurumu <> 'Iptal'
                GROUP BY 1 ORDER BY 1
                """, sellerId);
    }
}
