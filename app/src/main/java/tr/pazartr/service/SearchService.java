package tr.pazartr.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import tr.pazartr.db.Database;
import tr.pazartr.db.TableData;

/** Customer 2.1 İlan Keşif ve Filtreleme (Kaan, B4). Filters are appended to the WHERE clause. */
public final class SearchService {

    public enum Sort {
        NEWEST("i.olusturmatarihi DESC", "En yeni"),
        OLDEST("i.olusturmatarihi ASC", "En eski"),
        PRICE_ASC("i.fiyat ASC", "Fiyat (artan)"),
        PRICE_DESC("i.fiyat DESC", "Fiyat (azalan)");

        final String sql;
        final String label;

        Sort(String sql, String label) {
            this.sql = sql;
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** Every field is optional (null / blank = no filter). */
    public record Criteria(Integer kategoriId, String text, String il, String ilce, String mahalle,
                           BigDecimal minFiyat, BigDecimal maxFiyat,
                           String marka, String model, Integer minYil, Integer maxKm, String yakit, String vites,
                           String islemTipi, Integer minM2, String odaSayisi,
                           String urunDurumu, Boolean sadeceParamGuvende,
                           Sort sort, int limit) {
    }

    private final Database db;

    public SearchService(Database db) {
        this.db = db;
    }

    public TableData search(Criteria c) {
        StringBuilder sql = new StringBuilder("""
                SELECT i.ilanid AS "İlan No", i.baslik AS "Başlık", i.fiyat AS "Fiyat", k.kategoriadi AS "Kategori",
                       a.il AS "İl", a.ilce AS "İlçe", a.mahalle AS "Mahalle",
                       coalesce(v.marka || ' ' || v.model || ' · ' || v.modelyili || ' · ' || v.kilometre || ' km',
                                e.islemtipi || ' · ' || e.odasayisi || ' · ' || e.metrekarenet || ' m²',
                                ie.urundurumu || CASE WHEN ie.paramguvendeaktifmi THEN ' · Param Güvende' ELSE '' END)
                           AS "Özet",
                       i.olusturmatarihi AS "Tarih"
                FROM ilan i
                JOIN adres a     ON a.adresid = i.adresid
                JOIN kategori k  ON k.kategoriid = i.kategoriid
                LEFT JOIN vasita_ilani v     ON v.ilanid = i.ilanid
                LEFT JOIN emlak_ilani e      ON e.ilanid = i.ilanid
                LEFT JOIN ikinci_el_ilani ie ON ie.ilanid = i.ilanid
                WHERE i.durum = 'Yayinda'
                """);
        List<Object> p = new ArrayList<>();

        if (c.kategoriId() != null) {
            // the chosen category and all of its descendants
            sql.append("""
                     AND i.kategoriid IN (
                        WITH RECURSIVE alt AS (
                            SELECT kategoriid FROM kategori WHERE kategoriid = ?
                            UNION ALL
                            SELECT k2.kategoriid FROM kategori k2 JOIN alt ON k2.ustkategoriid = alt.kategoriid)
                        SELECT kategoriid FROM alt)
                    """);
            p.add(c.kategoriId());
        }
        eq(sql, p, "a.il", c.il());
        eq(sql, p, "a.ilce", c.ilce());
        eq(sql, p, "a.mahalle", c.mahalle());
        if (!Models.blank(c.text())) {
            sql.append(" AND (i.baslik ILIKE ? OR i.aciklama ILIKE ?)");
            p.add("%" + c.text().strip() + "%");
            p.add("%" + c.text().strip() + "%");
        }
        cmp(sql, p, "i.fiyat >= ?", c.minFiyat());
        cmp(sql, p, "i.fiyat <= ?", c.maxFiyat());
        // vasıta
        if (!Models.blank(c.marka())) { sql.append(" AND v.marka ILIKE ?"); p.add(c.marka().strip() + "%"); }
        if (!Models.blank(c.model())) { sql.append(" AND v.model ILIKE ?"); p.add("%" + c.model().strip() + "%"); }
        cmp(sql, p, "v.modelyili >= ?", c.minYil());
        cmp(sql, p, "v.kilometre <= ?", c.maxKm());
        eq(sql, p, "v.yakittipi", c.yakit());
        eq(sql, p, "v.vitestipi", c.vites());
        // emlak
        eq(sql, p, "e.islemtipi", c.islemTipi());
        cmp(sql, p, "e.metrekarenet >= ?", c.minM2());
        eq(sql, p, "e.odasayisi", c.odaSayisi());
        // ikinci el
        eq(sql, p, "ie.urundurumu", c.urunDurumu());
        if (Boolean.TRUE.equals(c.sadeceParamGuvende())) sql.append(" AND ie.paramguvendeaktifmi");

        sql.append(" ORDER BY ").append((c.sort() == null ? Sort.NEWEST : c.sort()).sql).append(", i.ilanid DESC");
        sql.append(" LIMIT ?");
        p.add(c.limit() <= 0 ? 500 : c.limit());
        return db.table(sql.toString(), p.toArray());
    }

    private static void eq(StringBuilder sql, List<Object> p, String col, String v) {
        if (!Models.blank(v)) {
            sql.append(" AND ").append(col).append(" = ?");
            p.add(v.strip());
        }
    }

    private static void cmp(StringBuilder sql, List<Object> p, String cond, Object v) {
        if (v != null) {
            sql.append(" AND ").append(cond);
            p.add(v);
        }
    }
}
