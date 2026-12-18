-- =====================================================================
-- PazarTR: Admin 4.3 "Analitik Raporlama" complex queries (Kaan, B8)
-- Single source: AnalyticsService loads each block by its "-- name:" tag.
-- Can also be run in psql (replace ? with values).
-- =====================================================================

-- name: kategori_satis_30g
-- 1) Kategori bazında son 30 günün ortalama satış süresi ve ciro
WITH RECURSIVE kok AS (
    SELECT kategoriid, kategoriadi AS kokadi FROM kategori WHERE ustkategoriid IS NULL
    UNION ALL
    SELECT k.kategoriid, kok.kokadi FROM kategori k JOIN kok ON k.ustkategoriid = kok.kategoriid
)
SELECT kok.kokadi                                  AS "Ana Kategori",
       k.kategoriadi                               AS "Kategori",
       count(*)                                    AS "Satış",
       sum(s.toplamtutar)                          AS "Ciro (TL)",
       round(avg(s.toplamtutar), 2)                AS "Ort. Sepet (TL)",
       round(avg(extract(epoch FROM s.siparistarihi - i.olusturmatarihi)) / 86400.0, 1)
                                                   AS "Ort. Satış Süresi (gün)"
FROM siparis s
JOIN ilan i     ON i.ilanid = s.ilanid
JOIN kategori k ON k.kategoriid = i.kategoriid
JOIN kok        ON kok.kategoriid = i.kategoriid
WHERE s.siparisdurumu <> 'Iptal'
  AND s.siparistarihi >= now() - interval '30 days'
GROUP BY kok.kokadi, k.kategoriid, k.kategoriadi
ORDER BY "Ciro (TL)" DESC;

-- name: firsat_ilanlari
-- 2) Fiyatı aynı kategori + aynı ildeki yayındaki ilanların ortalamasının altında kalan fırsat ilanları
-- Emlak: kiralık ve satılık ilanlar ayrı karşılaştırılır (kira bedeli satış fiyatıyla kıyaslanmaz).
WITH aktif AS (
    SELECT i.ilanid, i.baslik, i.fiyat, i.kategoriid, a.il, i.kullaniciid,
           avg(i.fiyat) OVER (PARTITION BY i.kategoriid, a.il, e.islemtipi) AS ortalama,
           count(*)     OVER (PARTITION BY i.kategoriid, a.il, e.islemtipi) AS emsal
    FROM ilan i
    JOIN adres a            ON a.adresid = i.adresid
    LEFT JOIN emlak_ilani e ON e.ilanid = i.ilanid
    WHERE i.durum = 'Yayinda'
)
SELECT x.ilanid                                         AS "İlan No",
       x.baslik                                         AS "Başlık",
       k.kategoriadi                                    AS "Kategori",
       x.il                                             AS "İl",
       x.fiyat                                          AS "Fiyat",
       round(x.ortalama, 2)                             AS "Kategori+İl Ort.",
       round(100 * (1 - x.fiyat / x.ortalama), 1)       AS "Ortalamanın Altında %",
       x.emsal                                          AS "Emsal İlan",
       u.ad || ' ' || u.soyad                           AS "Satıcı",
       u.telefon                                        AS "Telefon",
       m.ticariunvan                                    AS "Mağaza"
FROM aktif x
JOIN kategori k  ON k.kategoriid = x.kategoriid
JOIN kullanici u ON u.kullaniciid = x.kullaniciid
LEFT JOIN magaza m ON m.kullaniciid = u.kullaniciid
WHERE x.emsal >= 3
  AND x.fiyat < x.ortalama
ORDER BY "Ortalamanın Altında %" DESC
LIMIT 300;

-- name: kategori_ici_siralama
-- 3) En çok görüntülenen ve favorilenen ilanların kategori içindeki sıralaması (ilk ? sıra)
WITH g AS (SELECT ilanid, count(*) AS goruntulenme FROM ilan_goruntulenme_log GROUP BY ilanid),
     f AS (SELECT ilanid, count(*) AS favori FROM favori_listesi GROUP BY ilanid),
     r AS (
        SELECT i.ilanid, i.baslik, k.kategoriadi, i.durum,
               coalesce(g.goruntulenme, 0) AS gor, coalesce(f.favori, 0) AS fav,
               RANK() OVER (PARTITION BY i.kategoriid ORDER BY coalesce(g.goruntulenme, 0) DESC) AS gor_sira,
               RANK() OVER (PARTITION BY i.kategoriid ORDER BY coalesce(f.favori, 0) DESC)       AS fav_sira
        FROM ilan i
        JOIN kategori k ON k.kategoriid = i.kategoriid
        LEFT JOIN g ON g.ilanid = i.ilanid
        LEFT JOIN f ON f.ilanid = i.ilanid
     )
SELECT ilanid AS "İlan No", kategoriadi AS "Kategori", baslik AS "Başlık", durum AS "Durum",
       gor AS "Görüntülenme", gor_sira AS "Görüntülenme Sırası",
       fav AS "Favori", fav_sira AS "Favori Sırası"
FROM r
WHERE gor_sira <= ? OR fav_sira <= ?
ORDER BY kategoriadi, gor_sira, fav_sira;

-- name: ilan_goruntuleyenler
-- 4) Seçilen ilanı görüntüleyen kullanıcılar: görüntüleme sayısı + son görüntüleme.
--    /*FILTRE*/ is replaced by the il/ilçe/mahalle/cihaz/tarih conditions the admin picked.
SELECT u.kullaniciid                 AS "Kullanıcı No",
       u.ad || ' ' || u.soyad        AS "Kullanıcı",
       a.il                          AS "İl",
       a.ilce                        AS "İlçe",
       a.mahalle                     AS "Mahalle",
       count(*)                      AS "Görüntüleme",
       max(l.goruntulenmezamani)     AS "Son Görüntüleme",
       string_agg(DISTINCT l.cihaztipi::text, ', ') AS "Cihazlar"
FROM ilan_goruntulenme_log l
JOIN kullanici u ON u.kullaniciid = l.kullaniciid
JOIN adres a     ON a.adresid = u.adresid
WHERE l.ilanid = ? /*FILTRE*/
GROUP BY u.kullaniciid, u.ad, u.soyad, a.il, a.ilce, a.mahalle
ORDER BY "Görüntüleme" DESC, "Son Görüntüleme" DESC;

-- name: ilan_goruntuleyen_il_dagilimi
-- 4b) Same filters, distribution of viewers by province
SELECT a.il                              AS "İl",
       count(DISTINCT l.kullaniciid)     AS "Görüntüleyen Kişi",
       count(*)                          AS "Görüntüleme",
       round(100.0 * count(*) / sum(count(*)) OVER (), 1) AS "Pay %"
FROM ilan_goruntulenme_log l
JOIN kullanici u ON u.kullaniciid = l.kullaniciid
JOIN adres a     ON a.adresid = u.adresid
WHERE l.ilanid = ? /*FILTRE*/
GROUP BY a.il
ORDER BY "Görüntüleme" DESC;

-- name: magaza_karnesi
-- 5) Mağaza performans karnesi: satış, ciro, ortalama kargolama süresi, ciroya göre sıra
SELECT RANK() OVER (ORDER BY coalesce(sum(s.toplamtutar), 0) DESC) AS "Sıra",
       m.magazaid                       AS "Mağaza No",
       m.ticariunvan                    AS "Mağaza",
       m.pakettipi                      AS "Paket",
       count(s.siparisid)               AS "Satış",
       coalesce(sum(s.toplamtutar), 0)  AS "Ciro (TL)",
       round(avg(extract(epoch FROM kt.gonderimtarihi - s.siparistarihi)) / 3600.0, 1) AS "Ort. Kargolama (saat)",
       count(DISTINCT i.ilanid) FILTER (WHERE i.durum = 'Yayinda') AS "Yayındaki İlan"
FROM magaza m
LEFT JOIN ilan i        ON i.kullaniciid = m.kullaniciid
LEFT JOIN siparis s     ON s.ilanid = i.ilanid AND s.siparisdurumu <> 'Iptal'
LEFT JOIN kargo_takip kt ON kt.siparisid = s.siparisid
GROUP BY m.magazaid, m.ticariunvan, m.pakettipi
ORDER BY "Sıra", m.magazaid;

-- name: fiyat_dusus_etkisi
-- 6) Fiyat düşüşünün etkisi: düşüşten önceki ve sonraki 7 günün görüntülenme sayıları
SELECT fg.gecmisid                         AS "Kayıt",
       i.ilanid                            AS "İlan No",
       i.baslik                            AS "Başlık",
       fg.degisimtarihi                    AS "Düşüş Tarihi",
       fg.eskifiyat                        AS "Eski Fiyat",
       fg.yenifiyat                        AS "Yeni Fiyat",
       round(100 * (fg.eskifiyat - fg.yenifiyat) / fg.eskifiyat, 1) AS "Düşüş %",
       v.once                              AS "Önceki 7 Gün",
       v.sonra                             AS "Sonraki 7 Gün",
       CASE WHEN v.once = 0 THEN NULL
            ELSE round(100.0 * (v.sonra - v.once) / v.once, 1) END AS "Görüntülenme Değişimi %"
FROM fiyat_gecmisi fg
JOIN ilan i ON i.ilanid = fg.ilanid
CROSS JOIN LATERAL (
    SELECT count(*) FILTER (WHERE l.goruntulenmezamani <  fg.degisimtarihi) AS once,
           count(*) FILTER (WHERE l.goruntulenmezamani >= fg.degisimtarihi) AS sonra
    FROM ilan_goruntulenme_log l
    WHERE l.ilanid = fg.ilanid
      AND l.goruntulenmezamani >= fg.degisimtarihi - interval '7 days'
      AND l.goruntulenmezamani <  fg.degisimtarihi + interval '7 days'
) v
WHERE fg.yenifiyat < fg.eskifiyat
ORDER BY "Görüntülenme Değişimi %" DESC NULLS LAST
LIMIT 300;

-- name: aylik_ciro
-- 7) Ana kategori bazında aylık ciro, önceki aya göre değişim ve yıl içindeki toplam ciro
WITH RECURSIVE kok AS (
    SELECT kategoriid, kategoriadi AS kokadi FROM kategori WHERE ustkategoriid IS NULL
    UNION ALL
    SELECT k.kategoriid, kok.kokadi FROM kategori k JOIN kok ON k.ustkategoriid = kok.kategoriid
), aylik AS (
    SELECT kok.kokadi, date_trunc('month', s.siparistarihi) AS ay, sum(s.toplamtutar) AS ciro, count(*) AS satis
    FROM siparis s
    JOIN ilan i ON i.ilanid = s.ilanid
    JOIN kok    ON kok.kategoriid = i.kategoriid
    WHERE s.siparisdurumu <> 'Iptal'
    GROUP BY kok.kokadi, date_trunc('month', s.siparistarihi)
)
SELECT kokadi                                    AS "Ana Kategori",
       to_char(ay, 'YYYY-MM')                    AS "Ay",
       satis                                     AS "Satış",
       ciro                                      AS "Ciro (TL)",
       LAG(ciro) OVER w                          AS "Önceki Ay (TL)",
       round(100 * (ciro - LAG(ciro) OVER w) / LAG(ciro) OVER w, 1) AS "Değişim %",
       sum(ciro) OVER (PARTITION BY kokadi, date_trunc('year', ay)) AS "Yıllık Toplam (TL)"
FROM aylik
WINDOW w AS (PARTITION BY kokadi ORDER BY ay)
ORDER BY kokadi, ay;

-- name: donusum_orani
-- 8) Kategori bazında görüntülenmeden satışa dönüşüm oranı; genel ortalamanın üstündekiler işaretli
WITH g AS (
    SELECT i.kategoriid, count(*) AS goruntulenme
    FROM ilan_goruntulenme_log l JOIN ilan i ON i.ilanid = l.ilanid
    GROUP BY i.kategoriid
), s AS (
    SELECT kategoriid, count(*) AS satis FROM ilan WHERE durum = 'Satildi' GROUP BY kategoriid
), r AS (
    SELECT k.kategoriadi, g.goruntulenme, coalesce(s.satis, 0) AS satis,
           1000.0 * coalesce(s.satis, 0) / g.goruntulenme AS oran
    FROM g
    JOIN kategori k ON k.kategoriid = g.kategoriid
    LEFT JOIN s     ON s.kategoriid = g.kategoriid
), genel AS (
    SELECT 1000.0 * sum(satis) / nullif(sum(goruntulenme), 0) AS oran FROM r
)
SELECT r.kategoriadi                     AS "Kategori",
       r.goruntulenme                    AS "Görüntülenme",
       r.satis                           AS "Satılan İlan",
       round(r.oran, 2)                  AS "Dönüşüm (‰)",
       round(genel.oran, 2)              AS "Genel Ort. (‰)",
       r.oran > genel.oran               AS "Ortalamanın Üstünde"
FROM r CROSS JOIN genel
ORDER BY r.oran DESC;
