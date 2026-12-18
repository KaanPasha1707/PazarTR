-- =====================================================================
-- PazarTR: veritabanı seviyesinde rol bazlı erişim güvenliği (GRANT / REVOKE)
--
--   Grup rolü (NOLOGIN)   Giriş kullanıcısı      Kim kullanır
--   rol_yonetici          pazartr_yonetici       Uygulamada Admin rolüyle giriş yapan kullanıcı
--   rol_musteri           pazartr_musteri        Giriş/kayıt ekranı, Bireysel ve Mağaza kullanıcıları
--   rol_analist           pazartr_analist        Raporlama: YALNIZCA görüntüler (05_views.sql), salt okunur
--
-- Uygulama, giriş yapan kullanıcının rolüne göre veritabanına bu kullanıcılardan biriyle bağlanır
-- (AppContext.forUser). Böylece uygulamada bir hata olsa bile, örneğin bir müşteri oturumu
-- kategori silemez veya finansal kayıt silemez: PostgreSQL "permission denied" hatası verir.
-- Roller sunucu genelinde tanımlıdır; betik tekrar çalıştırılabilir (IF NOT EXISTS).
-- =====================================================================

DO $$
DECLARE r text;
BEGIN
    FOREACH r IN ARRAY ARRAY['rol_yonetici', 'rol_musteri', 'rol_analist'] LOOP
        IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = r) THEN
            EXECUTE format('CREATE ROLE %I NOLOGIN', r);
        END IF;
    END LOOP;
    FOREACH r IN ARRAY ARRAY['pazartr_yonetici', 'pazartr_musteri', 'pazartr_analist'] LOOP
        IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = r) THEN
            EXECUTE format('CREATE ROLE %I LOGIN PASSWORD %L', r, 'pazartr');
        END IF;
    END LOOP;
END $$;

GRANT rol_yonetici TO pazartr_yonetici;
GRANT rol_musteri  TO pazartr_musteri;
GRANT rol_analist  TO pazartr_analist;

-- Başlangıç: şemadaki her şey kapalı; yetkiler aşağıda tek tek açılır.
REVOKE ALL ON ALL TABLES    IN SCHEMA public FROM PUBLIC;
REVOKE ALL ON ALL SEQUENCES IN SCHEMA public FROM PUBLIC;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO rol_yonetici, rol_musteri, rol_analist;

-- ---------------------------------------------------------------------
-- rol_yonetici: tüm tablo ve görüntülerde tüm DML yetkileri.
-- Şema sahibinin yetkilerini de devralır: indeks performans karşılaştırması
-- (Yönetici 4.3) bir transaction içinde DROP INDEX yapıp ROLLBACK ettiği için
-- tablo sahibi yetkisi gerekir.
-- ---------------------------------------------------------------------
GRANT ALL PRIVILEGES ON ALL TABLES    IN SCHEMA public TO rol_yonetici;
GRANT ALL PRIVILEGES ON ALL SEQUENCES IN SCHEMA public TO rol_yonetici;
DO $$ BEGIN
    EXECUTE format('GRANT %I TO rol_yonetici', current_user);
END $$;

-- ---------------------------------------------------------------------
-- rol_musteri: alıcı + satıcı + mağaza işlemleri
-- ---------------------------------------------------------------------
GRANT SELECT ON ALL TABLES IN SCHEMA public TO rol_musteri;            -- ilan keşfi, detay, istatistik
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO rol_musteri;  -- yeni satırların kimlik değerleri

GRANT INSERT, UPDATE ON adres, kullanici, magaza, kullanici_cuzdan TO rol_musteri;     -- kayıt, profil
GRANT INSERT, UPDATE ON ilan, vasita_ilani, emlak_ilani, ikinci_el_ilani TO rol_musteri; -- ilan sihirbazı
GRANT INSERT, UPDATE, DELETE ON ilan_fotograf, favori_listesi TO rol_musteri;
GRANT DELETE ON ilan TO rol_musteri;                    -- siparişi olmayan kendi ilanını silme
GRANT INSERT, UPDATE ON siparis, havuz_hesabi, kargo_takip TO rol_musteri;   -- satın alma, kargo, onay
GRANT INSERT ON cuzdan_hareketi, fiyat_gecmisi, ilan_goruntulenme_log TO rol_musteri;
GRANT INSERT, UPDATE ON bildirim, mesaj TO rol_musteri;  -- bildirimleri trigger'lar ekler; okundu işareti

-- Kategori ağacı yalnızca yöneticinindir; finansal kayıtlar hiçbir müşteri oturumunda silinemez
-- (trigger'lara ek ikinci bir savunma hattı).
REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON kategori FROM rol_musteri;
REVOKE DELETE, TRUNCATE ON siparis, havuz_hesabi, kargo_takip, cuzdan_hareketi FROM rol_musteri;
REVOKE UPDATE, DELETE ON cuzdan_hareketi, fiyat_gecmisi, ilan_goruntulenme_log FROM rol_musteri;
-- Analiz görüntüleri müşteriye kapalı
REVOKE ALL ON v_kategori_agaci, v_ilan_vitrini, v_siparis_ozet, v_escrow_bekleyen,
              v_cuzdan_ozet, v_magaza_performans FROM rol_musteri;
GRANT SELECT ON v_kategori_agaci, v_ilan_vitrini TO rol_musteri;

-- ---------------------------------------------------------------------
-- rol_analist: yalnızca görüntüler, yalnızca okuma
-- ---------------------------------------------------------------------
GRANT SELECT ON v_kategori_agaci, v_ilan_vitrini, v_siparis_ozet, v_escrow_bekleyen,
                v_cuzdan_ozet, v_magaza_performans TO rol_analist;
