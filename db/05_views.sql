-- =====================================================================
-- PazarTR: görüntüler (VIEW)
-- Sık kullanılan birleşimleri tek bir isim altında toplar ve 06_roles.sql'deki
-- rol_analist rolüne yalnızca bu görüntüler açılır: analist ham tablolara
-- (parola özetleri, telefonlar, mesaj içerikleri) erişemez, yalnızca özet veriyi görür.
-- Bir görüntü sahibinin (tablo sahibinin) yetkileriyle çalıştığı için, görüntüye
-- SELECT yetkisi olan rol alttaki tablolara ayrıca yetki almadan okuyabilir.
-- =====================================================================

-- 1) Kategori ağacı: kendine referans veren KATEGORI tablosunun tam yolları (WITH RECURSIVE)
CREATE VIEW v_kategori_agaci AS
WITH RECURSIVE agac AS (
    SELECT kategoriid, ustkategoriid, kategoriadi, kategoriid AS kokid,
           kategoriadi::text AS yol, 0 AS derinlik
    FROM kategori WHERE ustkategoriid IS NULL
    UNION ALL
    SELECT k.kategoriid, k.ustkategoriid, k.kategoriadi, a.kokid,
           a.yol || ' > ' || k.kategoriadi, a.derinlik + 1
    FROM kategori k JOIN agac a ON k.ustkategoriid = a.kategoriid
)
SELECT kategoriid, ustkategoriid, kategoriadi, kokid, yol, derinlik FROM agac;

-- 2) Yayındaki ilanlar vitrini: ilan + kategori yolu + konum + satıcı / mağaza + favori sayısı
CREATE VIEW v_ilan_vitrini AS
SELECT i.ilanid, i.baslik, i.ilantipi, i.fiyat, i.olusturmatarihi,
       ka.yol                              AS kategori,
       a.il, a.ilce, a.mahalle,
       u.ad || ' ' || u.soyad              AS satici,
       m.ticariunvan                       AS magaza,
       (SELECT count(*) FROM favori_listesi f WHERE f.ilanid = i.ilanid) AS favori_sayisi,
       e.paramguvendeaktifmi               AS param_guvende
FROM ilan i
JOIN v_kategori_agaci ka ON ka.kategoriid = i.kategoriid
JOIN adres a             ON a.adresid = i.adresid
JOIN kullanici u         ON u.kullaniciid = i.kullaniciid
LEFT JOIN magaza m       ON m.kullaniciid = u.kullaniciid
LEFT JOIN ikinci_el_ilani e ON e.ilanid = i.ilanid
WHERE i.durum = 'Yayinda';

-- 3) Sipariş özeti: sipariş + ilan + alıcı + satıcı + havuz (escrow) + kargo, tek satırda
CREATE VIEW v_siparis_ozet AS
SELECT s.siparisid, s.siparistarihi, s.siparisdurumu, s.teslimattipi, s.toplamtutar,
       i.ilanid, i.baslik,
       alici.kullaniciid  AS aliciid,  alici.email  AS alici_email,
       satici.kullaniciid AS saticiid, satici.email AS satici_email,
       h.durum            AS havuz_durumu, h.blokezamani, h.cozulmezamani,
       k.kargofirmasi, k.takipkodu, k.kargodurumu, k.gonderimtarihi, k.teslimtarihi
FROM siparis s
JOIN ilan i            ON i.ilanid = s.ilanid
JOIN kullanici alici   ON alici.kullaniciid = s.aliciid
JOIN kullanici satici  ON satici.kullaniciid = i.kullaniciid
JOIN havuz_hesabi h    ON h.siparisid = s.siparisid
LEFT JOIN kargo_takip k ON k.siparisid = s.siparisid;

-- 4) Havuzda bekleyen para (Yönetici 4.2 ekranı bu görüntüyü kullanır), en eski en üstte
CREATE VIEW v_escrow_bekleyen AS
SELECT s.siparisid, h.havuzid, i.baslik, s.toplamtutar, s.siparisdurumu,
       alici.ad || ' ' || alici.soyad   AS alici,
       satici.ad || ' ' || satici.soyad AS satici,
       h.blokezamani,
       extract(day FROM now() - h.blokezamani)::int AS bloke_gun
FROM havuz_hesabi h
JOIN siparis s        ON s.siparisid = h.siparisid
JOIN ilan i           ON i.ilanid = s.ilanid
JOIN kullanici alici  ON alici.kullaniciid = s.aliciid
JOIN kullanici satici ON satici.kullaniciid = i.kullaniciid
WHERE h.durum = 'Blokede';

-- 5) Cüzdan özeti: kullanıcı başına bakiye ve hareket türlerine göre toplamlar (GROUP BY + FILTER)
CREATE VIEW v_cuzdan_ozet AS
SELECT u.kullaniciid, u.email, u.rol, c.bakiye,
       coalesce(sum(h.tutar) FILTER (WHERE h.harekettipi = 'Yukleme'), 0)         AS toplam_yukleme,
       coalesce(sum(h.tutar) FILTER (WHERE h.harekettipi = 'Bloke'), 0)           AS toplam_bloke,
       coalesce(sum(h.tutar) FILTER (WHERE h.harekettipi = 'SaticiyaAktarim'), 0) AS toplam_satis_geliri,
       coalesce(sum(h.tutar) FILTER (WHERE h.harekettipi = 'Iade'), 0)            AS toplam_iade,
       count(h.hareketid)                                                         AS hareket_sayisi
FROM kullanici u
JOIN kullanici_cuzdan c     ON c.kullaniciid = u.kullaniciid
LEFT JOIN cuzdan_hareketi h ON h.cuzdanid = c.cuzdanid
GROUP BY u.kullaniciid, u.email, u.rol, c.bakiye;

-- 6) Mağaza performansı: satış adedi, ciro, ortalama kargolama süresi, yayındaki ilan
CREATE VIEW v_magaza_performans AS
SELECT m.magazaid, m.ticariunvan, m.pakettipi,
       count(DISTINCT s.siparisid)                                   AS satis,
       coalesce(sum(s.toplamtutar), 0)                               AS ciro,
       round(avg(extract(epoch FROM k.gonderimtarihi - s.siparistarihi)) / 3600.0, 1) AS ort_kargolama_saat,
       (SELECT count(*) FROM ilan x WHERE x.kullaniciid = m.kullaniciid AND x.durum = 'Yayinda') AS yayindaki_ilan
FROM magaza m
LEFT JOIN ilan i        ON i.kullaniciid = m.kullaniciid
LEFT JOIN siparis s     ON s.ilanid = i.ilanid AND s.siparisdurumu <> 'Iptal'
LEFT JOIN kargo_takip k ON k.siparisid = s.siparisid
GROUP BY m.magazaid, m.ticariunvan, m.pakettipi, m.kullaniciid;
