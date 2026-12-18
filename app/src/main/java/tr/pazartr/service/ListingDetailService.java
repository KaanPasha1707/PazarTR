package tr.pazartr.service;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tr.pazartr.db.Database;
import tr.pazartr.db.TableData;

/** Customer 2.2 İlan Detay (Kaan, B5): details + view log. Purchase itself is OrderService (Nuh). */
public final class ListingDetailService {

    public record Detail(int ilanId, int ownerId, String tip, String durum, String baslik, String aciklama,
                         BigDecimal fiyat, boolean paramGuvende, Map<String, Object> info,
                         Map<String, Object> attributes, TableData photos, TableData priceHistory,
                         long viewerCount, long favoriteCount) {
    }

    private final Database db;

    public ListingDetailService(Database db) {
        this.db = db;
    }

    /**
     * Loads a listing. If {@code logView} and the viewer is not the owner, one row is written to
     * ILAN_GORUNTULENME_LOG (the DB trigger also drops owner views as a second guard).
     */
    public Detail open(int viewerId, int ilanId, boolean logView, String cihazTipi) {
        TableData t = db.table("""
                SELECT i.ilanid, i.kullaniciid, i.ilantipi, i.durum, i.baslik, i.aciklama, i.fiyat,
                       coalesce(ie.paramguvendeaktifmi, false) AS pg, i.olusturmatarihi,
                       k.kategoriadi, a.il, a.ilce, a.mahalle,
                       u.ad || ' ' || u.soyad AS satici, u.telefon, u.kayittarihi, m.ticariunvan, m.pakettipi
                FROM ilan i
                JOIN kategori k  ON k.kategoriid = i.kategoriid
                JOIN adres a     ON a.adresid = i.adresid
                JOIN kullanici u ON u.kullaniciid = i.kullaniciid
                LEFT JOIN magaza m ON m.kullaniciid = u.kullaniciid
                LEFT JOIN ikinci_el_ilani ie ON ie.ilanid = i.ilanid
                WHERE i.ilanid = ?
                """, ilanId);
        if (t.isEmpty()) throw new BusinessException("İlan bulunamadı.");
        Object[] r = t.rows().get(0);
        int owner = (Integer) r[1];
        String tip = (String) r[2];

        if (logView && owner != viewerId) {
            db.update("INSERT INTO ilan_goruntulenme_log (ilanid, kullaniciid, cihaztipi) VALUES (?, ?, ?)",
                    ilanId, viewerId, cihazTipi == null ? "Masaustu" : cihazTipi);
        }

        Map<String, Object> info = new LinkedHashMap<>();
        info.put("İlan No", r[0]);
        info.put("Kategori", r[9]);
        info.put("Konum", r[12] + ", " + r[11] + " / " + r[10]);
        info.put("Durum", r[3]);
        info.put("İlan Tarihi", r[8]);
        info.put("Satıcı", r[16] != null ? r[16] + " (Mağaza · " + r[17] + " paket)" : r[13]);
        info.put("Satıcı Telefon", r[14]);
        info.put("Üyelik", r[15]);

        Map<String, Object> attrs = new LinkedHashMap<>();
        String sub = switch (tip) {
            case "Vasita" -> """
                    SELECT marka AS "Marka", model AS "Model", modelyili AS "Model Yılı", kilometre AS "Kilometre",
                           yakittipi AS "Yakıt", vitestipi AS "Vites", kasatipi AS "Kasa", motorhacmi AS "Motor (cc)",
                           hasarkayditl AS "Hasar Kaydı (TL)" FROM vasita_ilani WHERE ilanid = ?""";
            case "Emlak" -> """
                    SELECT islemtipi AS "İşlem", metrekarenet AS "Net m²", odasayisi AS "Oda", binayasi AS "Bina Yaşı",
                           bulundugukat AS "Kat", isitmatipi AS "Isıtma", aidat AS "Aidat (TL)" FROM emlak_ilani WHERE ilanid = ?""";
            default -> """
                    SELECT urundurumu AS "Ürün Durumu", garantivarmi AS "Garanti", kargodesi AS "Kargo Desi",
                           paramguvendeaktifmi AS "Param Güvende" FROM ikinci_el_ilani WHERE ilanid = ?""";
        };
        TableData s = db.table(sub, ilanId);
        if (!s.isEmpty()) {
            for (int i = 0; i < s.columns().size(); i++) attrs.put(s.columns().get(i), s.rows().get(0)[i]);
        }

        TableData photos = db.table(
                "SELECT sirano, fotourl, vitrinmi FROM ilan_fotograf WHERE ilanid = ? ORDER BY vitrinmi DESC, sirano", ilanId);
        TableData history = db.table("""
                SELECT degisimtarihi AS "Tarih", eskifiyat AS "Eski Fiyat", yenifiyat AS "Yeni Fiyat",
                       round(100.0 * (yenifiyat - eskifiyat) / eskifiyat, 1) AS "Değişim %"
                FROM fiyat_gecmisi WHERE ilanid = ? ORDER BY degisimtarihi DESC
                """, ilanId);
        TableData counts = db.table("""
                SELECT (SELECT count(DISTINCT kullaniciid) FROM ilan_goruntulenme_log WHERE ilanid = ?),
                       (SELECT count(*) FROM favori_listesi WHERE ilanid = ?)
                """, ilanId, ilanId);
        Object[] cnt = counts.rows().get(0);

        return new Detail(ilanId, owner, tip, (String) r[3], (String) r[4], (String) r[5], (BigDecimal) r[6],
                (Boolean) r[7], info, attrs, photos, history, ((Number) cnt[0]).longValue(),
                ((Number) cnt[1]).longValue());
    }

    public List<String> photoUrls(Detail d) {
        return d.photos().rows().stream().map(r -> (String) r[1]).toList();
    }
}
