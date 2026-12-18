package tr.pazartr.service;

import static tr.pazartr.db.Database.execute;
import static tr.pazartr.db.Database.queryInt;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Year;
import java.util.List;

import tr.pazartr.db.Database;
import tr.pazartr.db.TableData;
import tr.pazartr.service.Models.EmlakDetails;
import tr.pazartr.service.Models.IkinciElDetails;
import tr.pazartr.service.Models.NewListing;
import tr.pazartr.service.Models.Photo;
import tr.pazartr.service.Models.VasitaDetails;

/** Seller panel 3.1 (wizard) and 3.2 (listing management). Nuh: A8, A9. */
public final class ListingService {

    private final Database db;

    public ListingService(Database db) {
        this.db = db;
    }

    // =====================================================================
    // 3.1  Yeni İlan Ekleme Sihirbazı (Transaction)
    // =====================================================================

    /**
     * ADRES (optional) -> ILAN -> subtype row -> ILAN_FOTOGRAF rows, all in one transaction.
     * The listing is live (Yayinda) immediately; there is no approval step.
     */
    public int create(int sellerId, NewListing l) {
        validate(l);
        return db.tx(c -> {
            Integer root = queryInt(c, """
                    WITH RECURSIVE yukari AS (
                        SELECT kategoriid, ustkategoriid FROM kategori WHERE kategoriid = ?
                        UNION ALL
                        SELECT k.kategoriid, k.ustkategoriid FROM kategori k JOIN yukari y ON k.kategoriid = y.ustkategoriid
                    ) SELECT kategoriid FROM yukari WHERE ustkategoriid IS NULL
                    """, l.kategoriId());
            if (root == null || root != l.tip().rootKategoriId)
                throw new BusinessException("Seçilen kategori " + l.tip() + " ilan tipine ait değil.");

            int adresId;
            if (l.address() == null) {
                adresId = queryInt(c, "SELECT adresid FROM kullanici WHERE kullaniciid = ?", sellerId);
            } else {
                adresId = queryInt(c,
                        "INSERT INTO adres (il, ilce, mahalle, acikadres) VALUES (?,?,?,?) RETURNING adresid",
                        l.address().il(), l.address().ilce(), l.address().mahalle(), l.address().acikAdres().strip());
            }

            int ilanId = queryInt(c, """
                    INSERT INTO ilan (kullaniciid, kategoriid, adresid, ilantipi, baslik, aciklama, fiyat)
                    VALUES (?,?,?,?,?,?,?) RETURNING ilanid
                    """, sellerId, l.kategoriId(), adresId, l.tip().name(), l.baslik().strip(), l.aciklama().strip(),
                    l.fiyat());

            switch (l.details()) {
                case VasitaDetails v -> execute(c, """
                        INSERT INTO vasita_ilani (ilanid, marka, model, modelyili, kilometre, yakittipi, vitestipi,
                                                  kasatipi, motorhacmi, hasarkayditl)
                        VALUES (?,?,?,?,?,?,?,?,?,?)
                        """, ilanId, v.marka(), v.model(), v.modelYili(), v.kilometre(), v.yakitTipi(), v.vitesTipi(),
                        v.kasaTipi(), v.motorHacmi(), v.hasarKaydiTL() == null ? BigDecimal.ZERO : v.hasarKaydiTL());
                case EmlakDetails e -> execute(c, """
                        INSERT INTO emlak_ilani (ilanid, islemtipi, metrekarenet, odasayisi, binayasi, bulundugukat,
                                                 isitmatipi, aidat)
                        VALUES (?,?,?,?,?,?,?,?)
                        """, ilanId, e.islemTipi(), e.metrekareNet(), e.odaSayisi(), e.binaYasi(), e.bulunduguKat(),
                        e.isitmaTipi(), e.aidat());
                case IkinciElDetails k -> execute(c, """
                        INSERT INTO ikinci_el_ilani (ilanid, urundurumu, garantivarmi, kargodesi, paramguvendeaktifmi)
                        VALUES (?,?,?,?,?)
                        """, ilanId, k.urunDurumu(), k.garantiVarMi(), k.kargoDesi(), k.paramGuvendeAktifMi());
            }

            insertPhotos(c, ilanId, l.photos());
            return ilanId;
        });
    }

    private static void insertPhotos(Connection c, int ilanId, List<Photo> photos) throws SQLException {
        if (photos == null || photos.isEmpty()) return;
        boolean anyVitrin = photos.stream().anyMatch(Photo::vitrin);
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO ilan_fotograf (ilanid, sirano, fotourl, vitrinmi) VALUES (?,?,?,?)")) {
            short sira = 1;
            for (Photo p : photos) {
                ps.setInt(1, ilanId);
                ps.setShort(2, sira);
                ps.setString(3, p.url());
                ps.setBoolean(4, anyVitrin ? p.vitrin() : sira == 1);   // default showcase = first photo
                ps.addBatch();
                sira++;
            }
            ps.executeBatch();
        }
    }

    private static void validate(NewListing l) {
        if (l.tip() == null || l.details() == null) throw new BusinessException("İlan tipi seçilmeli.");
        if (Models.blank(l.baslik()) || l.baslik().strip().length() < 5)
            throw new BusinessException("Başlık en az 5 karakter olmalı.");
        if (Models.blank(l.aciklama())) throw new BusinessException("Açıklama zorunludur.");
        if (l.fiyat() == null || l.fiyat().signum() <= 0) throw new BusinessException("Fiyat sıfırdan büyük olmalı.");
        if (l.address() != null) l.address().validate();
        if (l.photos() != null && l.photos().stream().filter(Photo::vitrin).count() > 1)
            throw new BusinessException("Yalnızca bir vitrin fotoğrafı seçilebilir.");
        boolean typeMatches = switch (l.details()) {
            case VasitaDetails v -> {
                if (Models.blank(v.marka()) || Models.blank(v.model())) throw new BusinessException("Marka ve model zorunludur.");
                if (v.modelYili() < 1950 || v.modelYili() > Year.now().getValue() + 1)
                    throw new BusinessException("Model yılı geçersiz.");
                if (v.kilometre() < 0) throw new BusinessException("Kilometre negatif olamaz.");
                yield l.tip() == Models.IlanTipi.Vasita;
            }
            case EmlakDetails e -> {
                if (e.metrekareNet() <= 0) throw new BusinessException("Net metrekare sıfırdan büyük olmalı.");
                if (e.binaYasi() < 0) throw new BusinessException("Bina yaşı negatif olamaz.");
                yield l.tip() == Models.IlanTipi.Emlak;
            }
            case IkinciElDetails k -> {
                if (k.kargoDesi() == null || k.kargoDesi().signum() <= 0)
                    throw new BusinessException("Kargo desisi sıfırdan büyük olmalı.");
                yield l.tip() == Models.IlanTipi.IkinciEl;
            }
        };
        if (!typeMatches) throw new BusinessException("İlan tipi ile girilen özellikler uyuşmuyor.");
    }

    // =====================================================================
    // 3.2  İlan Yönetimi ve Fiyat Güncelleme
    // =====================================================================

    public TableData myListings(int sellerId) {
        return db.table("""
                SELECT i.ilanid AS "İlan No", i.baslik AS "Başlık", i.ilantipi AS "Tip", k.kategoriadi AS "Kategori",
                       i.fiyat AS "Fiyat", i.durum AS "Durum", i.olusturmatarihi AS "Oluşturma",
                       (SELECT count(*) FROM favori_listesi f WHERE f.ilanid = i.ilanid) AS "Favori",
                       EXISTS (SELECT 1 FROM siparis s WHERE s.ilanid = i.ilanid) AS "Siparişi Var"
                FROM ilan i JOIN kategori k ON k.kategoriid = i.kategoriid
                WHERE i.kullaniciid = ?
                ORDER BY i.olusturmatarihi DESC
                """, sellerId);
    }

    /** Fiyat güncelleme: FIYAT_GECMISI row and favourite notifications are created by trigger. */
    public void updatePrice(int sellerId, int ilanId, BigDecimal newPrice) {
        if (newPrice == null || newPrice.signum() <= 0) throw new BusinessException("Fiyat sıfırdan büyük olmalı.");
        db.tx(c -> {
            Listing l = lockOwned(c, sellerId, ilanId);
            if (l.durum.equals("Satildi")) throw new BusinessException("Satılmış ilanın fiyatı değiştirilemez.");
            if (l.fiyat.compareTo(newPrice) == 0) throw new BusinessException("Yeni fiyat mevcut fiyatla aynı.");
            execute(c, "UPDATE ilan SET fiyat = ? WHERE ilanid = ?", newPrice, ilanId);
            return null;
        });
    }

    /** Pasife alma. */
    public void deactivate(int sellerId, int ilanId) {
        db.tx(c -> {
            Listing l = lockOwned(c, sellerId, ilanId);
            if (!l.durum.equals("Yayinda")) throw new BusinessException("Yalnızca yayındaki ilan pasife alınabilir.");
            execute(c, "UPDATE ilan SET durum = 'Pasif' WHERE ilanid = ?", ilanId);
            return null;
        });
    }

    /** Yeniden yayına alma: only a passive listing without an active order. */
    public void republish(int sellerId, int ilanId) {
        db.tx(c -> {
            Listing l = lockOwned(c, sellerId, ilanId);
            if (!l.durum.equals("Pasif")) throw new BusinessException("Yalnızca pasif ilan yeniden yayına alınabilir.");
            if (hasActiveOrder(c, ilanId)) throw new BusinessException("İlanın aktif bir siparişi var.");
            execute(c, "UPDATE ilan SET durum = 'Yayinda' WHERE ilanid = ?", ilanId);
            return null;
        });
    }

    /** Vasıta / Emlak are sold outside the platform; the seller marks them sold. */
    public void markSold(int sellerId, int ilanId) {
        db.tx(c -> {
            Listing l = lockOwned(c, sellerId, ilanId);
            if (l.tip.equals("IkinciEl"))
                throw new BusinessException("İkinci El ilanları Param Güvende siparişi ile satılır.");
            if (l.durum.equals("Satildi")) throw new BusinessException("İlan zaten satıldı.");
            execute(c, "UPDATE ilan SET durum = 'Satildi' WHERE ilanid = ?", ilanId);
            return null;
        });
    }

    public enum DeleteResult { DELETED, PASSIVATED, KEPT_SOLD }

    /**
     * Delete: without orders the listing is deleted and CASCADE removes subtype row, photos, price
     * history, favourites, views, notifications and messages. With orders (financial history) it
     * cannot be deleted (RESTRICT) and is made passive instead (report 3.6).
     */
    public DeleteResult delete(int sellerId, int ilanId) {
        return db.tx(c -> {
            Listing l = lockOwned(c, sellerId, ilanId);
            boolean hasOrders = queryInt(c, "SELECT count(*)::int FROM siparis WHERE ilanid = ?", ilanId) > 0;
            if (!hasOrders) {
                execute(c, "DELETE FROM ilan WHERE ilanid = ?", ilanId);
                return DeleteResult.DELETED;
            }
            if (l.durum.equals("Yayinda")) {
                execute(c, "UPDATE ilan SET durum = 'Pasif' WHERE ilanid = ?", ilanId);
                return DeleteResult.PASSIVATED;
            }
            return l.durum.equals("Satildi") ? DeleteResult.KEPT_SOLD : DeleteResult.PASSIVATED;
        });
    }

    // ---------- helpers ----------

    private record Listing(String durum, String tip, BigDecimal fiyat) {
    }

    private static Listing lockOwned(Connection c, int sellerId, int ilanId) throws SQLException {
        try (PreparedStatement ps = Database.prepare(c,
                "SELECT durum, ilantipi, fiyat, kullaniciid FROM ilan WHERE ilanid = ? FOR UPDATE", ilanId);
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) throw new BusinessException("İlan bulunamadı.");
            if (rs.getInt("kullaniciid") != sellerId) throw new BusinessException("Bu ilan size ait değil.");
            return new Listing(rs.getString("durum"), rs.getString("ilantipi"), rs.getBigDecimal("fiyat"));
        }
    }

    static boolean hasActiveOrder(Connection c, int ilanId) throws SQLException {
        return queryInt(c, "SELECT count(*)::int FROM siparis WHERE ilanid = ? AND siparisdurumu <> 'Iptal'", ilanId) > 0;
    }
}
