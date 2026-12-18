package tr.pazartr.ui.console;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import tr.pazartr.service.AnalyticsService;

/**
 * The ready-made SQL of the demo, grouped like the demo guide (A-F). Each scenario says what it
 * shows and what to expect; the "D" ones must fail with the rule's own error message.
 * {@code DemoScenariosTest} runs every one of them against the real seeded database.
 */
public final class DemoScenarios {

    /** What a scenario must produce: success, or an error containing a text / having a SQLSTATE. */
    public record Expect(boolean error, String contains, String sqlState) {
        public static Expect ok() {
            return new Expect(false, null, null);
        }

        public static Expect fails(String contains) {
            return new Expect(true, contains, null);
        }

        public static Expect failsState(String sqlState) {
            return new Expect(true, null, sqlState);
        }

        public boolean matches(SqlSession.Result r) {
            if (!error) return r.ok();
            if (r.ok()) return false;
            if (sqlState != null && !sqlState.equals(r.sqlState())) return false;
            return contains == null || (r.error() != null && r.error().contains(contains));
        }
    }

    /** window: 0 = any console, 1 / 2 = the two consoles of the locking demo. */
    public record Scenario(String group, String title, String explain, String sql, Expect expect, int window) {
        @Override
        public String toString() {
            return title;
        }
    }

    public static final String A = "A · Veritabanı tasarımı";
    public static final String B = "B · Param Güvende satın alma (uygulamadaki adımların kanıtı)";
    public static final String C = "C · Transaction ve eşzamanlılık (kilit)";
    public static final String D = "D · Bütünlük kuralları (hepsi HATA vermeli)";
    public static final String E = "E · Analitik sorgular ve indeks performansı";
    public static final String F = "F · Faydalı sorgular";
    public static final String G = "G · View'lar ve rol bazlı güvenlik (GRANT/REVOKE)";

    /** demo.satici's newest listing = the one created in the app during step B1. */
    static final String DEMO = """
            WITH demo AS (
              SELECT max(ilanid) AS ilanid FROM ilan
              WHERE kullaniciid = (SELECT kullaniciid FROM kullanici WHERE email = 'demo.satici@pazartr.com'))
            """;

    /**
     * A fixed listing for the locking demo: second-hand, Param Güvende on, never ordered, nobody's
     * favourite (so marking it sold sends no notifications). Does not depend on its status, so the
     * same id is found again for the clean-up step.
     */
    static final String LOCK = """
            (SELECT min(i.ilanid) FROM ilan i JOIN ikinci_el_ilani e USING (ilanid)
             WHERE e.paramguvendeaktifmi
               AND NOT EXISTS (SELECT 1 FROM siparis s WHERE s.ilanid = i.ilanid)
               AND NOT EXISTS (SELECT 1 FROM favori_listesi f WHERE f.ilanid = i.ilanid))""";

    private DemoScenarios() {
    }

    public static List<Scenario> all() {
        List<Scenario> l = new ArrayList<>();

        // ------------------------------------------------------------------ A
        l.add(new Scenario(A, "A1. Tablolar (\\dt)",
                "Projedeki 19 tablo, yaklaşık satır sayıları ve diskteki boyutları. psql'deki \\dt komutunun aynısı.",
                "\\dt", Expect.ok(), 0));
        l.add(new Scenario(A, "A2. Tablo, trigger, FK, ENUM, view ve rol sayıları",
                "19 tablo, 20 trigger, 27 yabancı anahtar (FK), 13 ENUM tipi, 6 view, 3 yetki rolü.",
                """
                SELECT (SELECT count(*) FROM information_schema.tables
                        WHERE table_schema = 'public' AND table_type = 'BASE TABLE')          AS tablo,
                       (SELECT count(*) FROM pg_trigger t JOIN pg_class c ON c.oid = t.tgrelid
                        JOIN pg_namespace n ON n.oid = c.relnamespace
                        WHERE n.nspname = 'public' AND NOT t.tgisinternal)                    AS "trigger",
                       (SELECT count(*) FROM pg_constraint
                        WHERE contype = 'f' AND connamespace = 'public'::regnamespace)        AS yabanci_anahtar,
                       (SELECT count(*) FROM pg_type t JOIN pg_namespace n ON n.oid = t.typnamespace
                        WHERE n.nspname = 'public' AND t.typtype = 'e')                       AS enum_tipi,
                       (SELECT count(*) FROM information_schema.views
                        WHERE table_schema = 'public')                                        AS view,
                       (SELECT count(*) FROM pg_roles WHERE rolname LIKE 'rol\\_%')           AS yetki_rolu;
                """, Expect.ok(), 0));
        l.add(new Scenario(A, "A3. ilan tablosunun yapısı (\\d ilan)",
                "Sütunlar ve tipleri, CHECK kısıtları, yabancı anahtarlar, indeksler ve tabloya bağlı trigger'lar "
                        + "(sonuçlar ayrı sekmelerde).",
                "\\d ilan", Expect.ok(), 0));
        l.add(new Scenario(A, "A4. Satır sayıları (300.000 görüntülenme kaydı)",
                "Rapor en az 250.000 satırlık bir log tablosu istiyor: ilan_goruntulenme_log 300.000 satır, "
                        + "COPY ile toplu yüklendi.",
                """
                SELECT 'kullanici' AS tablo, count(*) FROM kullanici
                UNION ALL SELECT 'ilan', count(*) FROM ilan
                UNION ALL SELECT 'siparis', count(*) FROM siparis
                UNION ALL SELECT 'ilan_goruntulenme_log', count(*) FROM ilan_goruntulenme_log;
                """, Expect.ok(), 0));
        l.add(new Scenario(A, "A5. Trigger listesi",
                "20 trigger. trg_ilan_fiyat_degisti: fiyat geçmişi + bildirim; trg_*_tip / trg_*_total: ayrık (disjoint) "
                        + "ve tam (total) özelleştirme; trg_*_silinemez: finansal kayıtlar silinemez.",
                """
                SELECT event_object_table AS tablo, trigger_name, action_timing AS zaman,
                       string_agg(event_manipulation, ',') AS olay
                FROM information_schema.triggers
                GROUP BY 1, 2, 3 ORDER BY 1, 2;
                """, Expect.ok(), 0));
        l.add(new Scenario(A, "A6. ENUM tipleri (\\dT)",
                "Durum alanları serbest metin değil, ENUM: yanlış değer yazılamaz.",
                "\\dT", Expect.ok(), 0));
        l.add(new Scenario(A, "A7. Özelleştirme: her ilanın tam olarak bir alt tablo satırı var",
                "İLAN üst tip; VASITA_ILANI, EMLAK_ILANI, IKINCI_EL_ILANI alt tipler. Her satırda sayılardan yalnızca "
                        + "biri dolu ve ilan sayısına eşit: ayrık (disjoint) ve tam (total).",
                """
                SELECT i.ilantipi, count(*) AS ilan,
                       count(v.ilanid) AS vasita_satiri, count(e.ilanid) AS emlak_satiri,
                       count(k.ilanid) AS ikinci_el_satiri
                FROM ilan i
                LEFT JOIN vasita_ilani v    USING (ilanid)
                LEFT JOIN emlak_ilani e     USING (ilanid)
                LEFT JOIN ikinci_el_ilani k USING (ilanid)
                GROUP BY i.ilantipi ORDER BY 1;
                """, Expect.ok(), 0));
        l.add(new Scenario(A, "A8. Yabancı anahtarlar (27 FK)",
                "Her ilişkinin tanımı; ON DELETE davranışları (RESTRICT / CASCADE) burada görünür.",
                """
                SELECT conrelid::regclass AS tablo, conname AS kisit, pg_get_constraintdef(oid) AS tanim
                FROM pg_constraint
                WHERE contype = 'f' AND connamespace = 'public'::regnamespace
                ORDER BY 1, 2;
                """, Expect.ok(), 0));

        // ------------------------------------------------------------------ B
        l.add(new Scenario(B, "B1. Satıcının yeni ilanı (ilan + alt tablo)",
                "Uygulamada demo.satici 'Yeni İlan' sihirbazını bitirdikten sonra çalıştırın. ILAN satırı ve "
                        + "IKINCI_EL_ILANI satırı tek transaction'da eklendi.",
                DEMO + """
                SELECT i.ilanid, i.baslik, i.ilantipi, i.fiyat, i.durum, e.urundurumu, e.paramguvendeaktifmi
                FROM demo JOIN ilan i USING (ilanid) LEFT JOIN ikinci_el_ilani e USING (ilanid);
                """, Expect.ok(), 0));
        l.add(new Scenario(B, "B2. Görüntülenme kaydı (sahibinin bakışı sayılmaz)",
                "Alıcı ilanı açınca bir log satırı eklenir. Satıcı kendi ilanını açınca trigger (trg_log_sahip_atla) "
                        + "satırı sessizce atlar: listede yalnızca alıcı görünür.",
                DEMO + """
                SELECT l.logid, k.email, l.cihaztipi, l.goruntulenmezamani
                FROM demo JOIN ilan_goruntulenme_log l USING (ilanid)
                JOIN kullanici k ON k.kullaniciid = l.kullaniciid
                ORDER BY l.logid;
                """, Expect.ok(), 0));
        l.add(new Scenario(B, "B3. Fiyat düşünce: fiyat geçmişi + bildirim (trigger)",
                "Uygulama yalnızca UPDATE ilan SET fiyat = … çalıştırdı. Fiyat geçmişi satırını ve favorileyen "
                        + "alıcıya giden bildirimi trg_ilan_fiyat_degisti oluşturdu.",
                DEMO + """
                SELECT g.eskifiyat, g.yenifiyat, g.degisimtarihi
                FROM demo JOIN fiyat_gecmisi g USING (ilanid) ORDER BY g.degisimtarihi;
                """ + DEMO + """
                SELECT k.email, b.bildirimtipi, b.mesaj
                FROM demo JOIN bildirim b USING (ilanid) JOIN kullanici k ON k.kullaniciid = b.kullaniciid
                ORDER BY b.bildirimid;
                """, Expect.ok(), 0));
        l.add(new Scenario(B, "B4. Param Güvende ödemesi: sipariş + havuz + hareket",
                "Tek transaction'da 6 adım: ilan kilitlendi (FOR UPDATE), bakiye düşüldü, SIPARIS eklendi, "
                        + "HAVUZ_HESABI = Blokede, CUZDAN_HAREKETI = Bloke, ilan = Satildi.",
                DEMO + """
                SELECT s.siparisid, s.teslimattipi, s.toplamtutar, s.siparisdurumu, h.durum AS havuz, i.durum AS ilan_durumu
                FROM demo JOIN siparis s USING (ilanid) JOIN havuz_hesabi h USING (siparisid)
                JOIN ilan i ON i.ilanid = s.ilanid;
                """ + DEMO + """
                SELECT k.email, h.harekettipi, h.tutar, h.islemzamani
                FROM demo JOIN siparis s USING (ilanid) JOIN cuzdan_hareketi h USING (siparisid)
                JOIN kullanici_cuzdan c ON c.cuzdanid = h.cuzdanid JOIN kullanici k ON k.kullaniciid = c.kullaniciid
                ORDER BY h.hareketid;
                """, Expect.ok(), 0));
        l.add(new Scenario(B, "B6. Kargo kaydı",
                "Satıcı 'Kargoya Ver' dedikten sonra: KARGO_TAKIP satırı eklendi ve sipariş Kargolandi oldu (tek transaction).",
                DEMO + """
                SELECT s.siparisdurumu, k.kargofirmasi, k.takipkodu, k.kargodurumu, k.gonderimtarihi, k.teslimtarihi
                FROM demo JOIN siparis s USING (ilanid) JOIN kargo_takip k USING (siparisid);
                """, Expect.ok(), 0));
        l.add(new Scenario(B, "B7. Teslim onayı: para satıcıya geçti",
                "Alıcı onaylayınca havuz SaticiyaAktarildi, sipariş Tamamlandi, satıcının bakiyesi arttı.",
                DEMO + """
                SELECT s.siparisdurumu, h.durum AS havuz, h.cozulmezamani
                FROM demo JOIN siparis s USING (ilanid) JOIN havuz_hesabi h USING (siparisid);
                SELECT k.email, c.bakiye
                FROM kullanici_cuzdan c JOIN kullanici k USING (kullaniciid)
                WHERE k.email IN ('demo.alici@pazartr.com', 'demo.satici@pazartr.com') ORDER BY 1;
                """, Expect.ok(), 0));
        l.add(new Scenario(B, "B8. Yöneticinin son iadesi",
                "Yönetici 'Escrow Havuzu'ndan iade edince: alıcıya Iade hareketi, havuz AliciyaIadeEdildi, "
                        + "sipariş Iptal, ilan yeniden Yayinda.",
                """
                SELECT s.siparisid, s.siparisdurumu, h.durum AS havuz, h.cozulmezamani, i.durum AS ilan_durumu
                FROM siparis s JOIN havuz_hesabi h USING (siparisid) JOIN ilan i USING (ilanid)
                WHERE s.siparisdurumu = 'Iptal' AND h.cozulmezamani IS NOT NULL
                ORDER BY h.cozulmezamani DESC LIMIT 1;
                """, Expect.ok(), 0));

        // ------------------------------------------------------------------ C
        l.add(new Scenario(C, "C1. ROLLBACK: hatalı adım her şeyi geri alır",
                "Bakiyeden 100 milyon TL düşmeye çalışır; CHECK (bakiye >= 0) kısıtı reddeder ve işlem geri alınır. "
                        + "Sonra C1b ile bakiyenin değişmediğini görün.",
                """
                BEGIN;
                UPDATE kullanici_cuzdan SET bakiye = bakiye - 100000000
                WHERE kullaniciid = (SELECT kullaniciid FROM kullanici WHERE email = 'demo.alici@pazartr.com');
                ROLLBACK;
                """, Expect.fails("chk_cuzdan_bakiye"), 0));
        l.add(new Scenario(C, "C1b. Bakiye değişmedi mi?",
                "C1'den sonra: alıcının bakiyesi aynı kaldı.",
                """
                SELECT k.email, c.bakiye FROM kullanici_cuzdan c JOIN kullanici k USING (kullaniciid)
                WHERE k.email = 'demo.alici@pazartr.com';
                """, Expect.ok(), 0));
        l.add(new Scenario(C, "C2. Satın alma transaction'ı adım adım (sonunda ROLLBACK)",
                "OrderService.purchase'ın yaptığı 6 adımın SQL hali. Her adımın sonucu ayrı görünür; en sondaki "
                        + "ROLLBACK yüzünden veritabanında hiçbir şey değişmez.",
                "SELECT " + LOCK + """
                 AS ilan,
                       (SELECT kullaniciid FROM kullanici WHERE email = 'demo.alici@pazartr.com') AS alici \\gset
                BEGIN;
                -- 1) ilanı kilitle ve hâlâ satışta mı bak
                SELECT ilanid, baslik, durum, fiyat FROM ilan WHERE ilanid = :ilan FOR UPDATE;
                SELECT fiyat FROM ilan WHERE ilanid = :ilan \\gset
                -- 2) bakiyeyi kontrol et ve düş (yetersizse 0 satır döner)
                UPDATE kullanici_cuzdan SET bakiye = bakiye - :fiyat WHERE kullaniciid = :alici AND bakiye >= :fiyat;
                -- 3) sipariş
                INSERT INTO siparis (ilanid, aliciid, teslimattipi, toplamtutar)
                VALUES (:ilan, :alici, 'Kargo', :fiyat) RETURNING siparisid \\gset
                -- 4) tutar havuzda bloke
                INSERT INTO havuz_hesabi (siparisid) VALUES (:siparisid);
                -- 5) cüzdan hareketi
                INSERT INTO cuzdan_hareketi (cuzdanid, siparisid, harekettipi, tutar)
                SELECT cuzdanid, :siparisid, 'Bloke', :fiyat FROM kullanici_cuzdan WHERE kullaniciid = :alici;
                -- 6) ilan satıldı
                UPDATE ilan SET durum = 'Satildi' WHERE ilanid = :ilan;
                -- transaction içindeki durum:
                SELECT s.siparisid, s.siparisdurumu, h.durum AS havuz, i.durum AS ilan
                FROM siparis s JOIN havuz_hesabi h USING (siparisid) JOIN ilan i USING (ilanid)
                WHERE s.siparisid = :siparisid;
                ROLLBACK;
                """, Expect.ok(), 0));
        l.add(new Scenario(C, "C3. Kilit – Pencere 1: ilanı kilitle",
                "İKİ SQL konsolu açın (Kontrol Paneli → SQL Konsolu, iki kez). Bunu 1. pencerede çalıştırın: "
                        + "BEGIN + SELECT … FOR UPDATE ilan satırını kilitler, transaction açık kalır.",
                "BEGIN;\nSELECT ilanid, baslik, durum FROM ilan\nWHERE ilanid = " + LOCK + "\nFOR UPDATE;\n",
                Expect.ok(), 1));
        l.add(new Scenario(C, "C4. Kilit – Pencere 2: aynı ilanı kilitlemeye çalış (BEKLER)",
                "Bunu 2. pencerede çalıştırın. Sorgu 'Çalışıyor… kilit bekleniyor' durumunda kalır, çünkü 1. pencere "
                        + "satırı kilitledi. Bu, iki alıcının aynı anda aynı ilanı alamamasının sebebidir.",
                "BEGIN;\nSELECT ilanid, baslik, durum FROM ilan\nWHERE ilanid = " + LOCK + "\nFOR UPDATE;\n",
                Expect.ok(), 2));
        l.add(new Scenario(C, "C5. Kilit – Pencere 1: sat ve COMMIT",
                "1. pencerede çalıştırın. COMMIT anında 2. pencere hemen devam eder ve durumu 'Satildi' görür: "
                        + "uygulama bu noktada 2. alıcıyı 'İlan artık satışta değil' diye reddeder.",
                "UPDATE ilan SET durum = 'Satildi'\nWHERE ilanid = " + LOCK + ";\nCOMMIT;\n",
                Expect.ok(), 1));
        l.add(new Scenario(C, "C6. Kilit – Pencere 2: ROLLBACK",
                "2. pencerede çalıştırın: 2. alıcının transaction'ı kapanır.",
                "ROLLBACK;\n", Expect.ok(), 2));
        l.add(new Scenario(C, "C7. Kilit – Temizlik: ilanı tekrar satışa aç",
                "Gösteriden sonra ilanı eski hâline döndürür (herhangi bir pencerede).",
                "UPDATE ilan SET durum = 'Yayinda'\nWHERE ilanid = " + LOCK + ";\n",
                Expect.ok(), 0));
        l.add(new Scenario(C, "C8. Kim kimi bekliyor? (pg_stat_activity)",
                "C4 beklerken 3. bir konsolda çalıştırın: bekleyen oturum ve onu bekleten oturumun numarası (PID) görünür. "
                        + "Konsol başlığında her pencerenin PID'i yazar.",
                """
                SELECT pid AS oturum, state AS durum, wait_event_type AS bekleme,
                       pg_blocking_pids(pid) AS bekleten_oturum, left(query, 70) AS son_sorgu
                FROM pg_stat_activity
                WHERE datname = current_database() AND pid <> pg_backend_pid()
                  AND backend_type = 'client backend'
                ORDER BY pid;
                """, Expect.ok(), 0));

        // ------------------------------------------------------------------ D
        l.add(new Scenario(D, "D1. Ayrık özelleştirme: İkinci El ilanına Emlak satırı eklenemez",
                "trg_emlak_tip: ilan tipi IkinciEl olduğu için emlak_ilani satırı reddedilir.",
                """
                BEGIN;
                INSERT INTO emlak_ilani (ilanid, islemtipi, metrekarenet, odasayisi, binayasi, bulundugukat, isitmatipi)
                VALUES (%s, 'Satilik', 100, '2+1', 5, '3', 'Kombi');
                ROLLBACK;
                """.formatted(LOCK), Expect.fails("tablosuna eklenemez"), 0));
        l.add(new Scenario(D, "D2. Tam özelleştirme: alt tablosu olmayan ilan COMMIT'te reddedilir",
                "Ertelenmiş (DEFERRABLE) kısıt trigger'ı COMMIT anında kontrol eder: Vasita ilanının vasita_ilani satırı yok.",
                """
                BEGIN;
                INSERT INTO ilan (kullaniciid, kategoriid, adresid, ilantipi, baslik, aciklama, fiyat)
                SELECT kullaniciid, 11, adresid, 'Vasita', 'Alt tablosuz ilan', 'x', 1000
                FROM kullanici WHERE email = 'demo.satici@pazartr.com';
                COMMIT;
                """, Expect.fails("alt tablo kaydı yok"), 0));
        l.add(new Scenario(D, "D3. Finansal kayıtlar silinemez",
                "Sipariş, havuz, kargo ve cüzdan hareketi satırları DELETE ile silinemez (trg_*_silinemez).",
                "DELETE FROM siparis WHERE siparisid = 1;\n", Expect.fails("silinemez"), 0));
        l.add(new Scenario(D, "D4. Kullanıcı kendi ilanını satın alamaz",
                "trg_siparis_kontrol: alıcı = ilan sahibi ise sipariş reddedilir.",
                """
                BEGIN;
                INSERT INTO siparis (ilanid, aliciid, teslimattipi, toplamtutar)
                SELECT ilanid, kullaniciid, 'Elden', 10 FROM ilan WHERE ilanid = %s;
                ROLLBACK;
                """.formatted(LOCK), Expect.fails("kendi ilanını"), 0));
        l.add(new Scenario(D, "D5. Kategori ağacında döngü olamaz",
                "Otomobil (10) kategorisi kendi alt kategorisi Sedan'ın (11) altına taşınamaz.",
                "UPDATE kategori SET ustkategoriid = 11 WHERE kategoriid = 10;\n", Expect.fails("döngü"), 0));
        l.add(new Scenario(D, "D6. Alt kategorisi olan kategori silinemez (RESTRICT)",
                "Yabancı anahtar ON DELETE RESTRICT: Vasıta kategorisinin altında kategoriler ve ilanlar var.",
                "DELETE FROM kategori WHERE kategoriid = 1;\n", Expect.failsState("23503"), 0));
        l.add(new Scenario(D, "D7. Bakiye eksiye düşemez (CHECK)",
                "CHECK (bakiye >= 0): cüzdan bakiyesi negatif olamaz.",
                """
                UPDATE kullanici_cuzdan SET bakiye = -1
                WHERE kullaniciid = (SELECT kullaniciid FROM kullanici WHERE email = 'demo.satici@pazartr.com');
                """, Expect.fails("chk_cuzdan_bakiye"), 0));
        l.add(new Scenario(D, "D8. Fiyat sıfır veya negatif olamaz (CHECK)",
                "CHECK (fiyat > 0) kısıtı.",
                "UPDATE ilan SET fiyat = 0 WHERE ilanid = " + LOCK + ";\n", Expect.failsState("23514"), 0));
        l.add(new Scenario(D, "D9. Satılmış ilanın fiyatı değiştirilemez",
                "trg_ilan_fiyat_kontrol: durum Satildi iken fiyat güncellenemez.",
                "UPDATE ilan SET fiyat = fiyat + 1\nWHERE ilanid = (SELECT min(ilanid) FROM ilan WHERE durum = 'Satildi');\n",
                Expect.fails("fiyatı değiştirilemez"), 0));
        l.add(new Scenario(D, "D10. İlan tipi sonradan değiştirilemez",
                "trg_ilan_tip_sabit: İkinci El ilanı Emlak'a çevrilemez (alt tablo tutarlılığı).",
                "UPDATE ilan SET ilantipi = 'Emlak' WHERE ilanid = " + LOCK + ";\n",
                Expect.fails("tipi değiştirilemez"), 0));
        l.add(new Scenario(D, "D11. Aynı e-posta ile iki kullanıcı olamaz (UNIQUE)",
                "kullanici.email UNIQUE.",
                "UPDATE kullanici SET email = 'demo.alici@pazartr.com' WHERE email = 'demo.satici@pazartr.com';\n",
                Expect.failsState("23505"), 0));
        l.add(new Scenario(D, "D12. Sahibin kendi bakışı loglanmaz (hata değil: 0 satır)",
                "trg_log_sahip_atla bu satırı sessizce atlar: sonuç 'INSERT: 0 satır etkilendi'.",
                """
                INSERT INTO ilan_goruntulenme_log (ilanid, kullaniciid, cihaztipi)
                SELECT ilanid, kullaniciid, 'Mobil' FROM ilan WHERE ilanid = %s;
                """.formatted(LOCK), Expect.ok(), 0));

        // ------------------------------------------------------------------ E
        Map<String, String> analytics = AnalyticsService.load();
        String[][] reports = {
            {"kategori_satis_30g", "E1. Kategori bazında son 30 gün: satış süresi ve ciro (WITH RECURSIVE)"},
            {"firsat_ilanlari", "E2. Fırsat ilanları: kategori + il ortalamasının altı (AVG() OVER)"},
            {"kategori_ici_siralama", "E3. Kategori içinde en çok görüntülenen/favorilenen (RANK() OVER)"},
            {"magaza_karnesi", "E4. Mağaza karnesi: satış, ciro, kargo süresi"},
            {"fiyat_dusus_etkisi", "E5. Fiyat düşüşünün etkisi: 7 gün önce/sonra (LATERAL + FILTER)"},
            {"aylik_ciro", "E6. Aylık ciro ve önceki aya göre değişim (LAG + SUM OVER)"},
            {"donusum_orani", "E7. Görüntülenme → satış dönüşüm oranı"},
        };
        for (String[] r : reports) {
            String sql = analytics.get(r[0]);
            if (sql == null) continue;
            sql = sql.replace("?", "3");     // only kategori_ici_siralama has a parameter (top N)
            l.add(new Scenario(E, r[1], "Yönetici panelindeki 'Analitik & İndeks' raporunun SQL'i "
                    + "(app/src/main/resources/analytics.sql).", sql + ";\n", Expect.ok(), 0));
        }
        l.add(new Scenario(E, "E8. Bir ilanı kimler, hangi ilden görüntüledi",
                "Görüntüleyenin konumu kullanıcının kayıtlı adresidir (rapordaki gibi).",
                """
                SELECT ilanid AS top_ilan FROM ilan_goruntulenme_log GROUP BY ilanid ORDER BY count(*) DESC LIMIT 1 \\gset
                SELECT a.il, count(DISTINCT l.kullaniciid) AS kisi, count(*) AS goruntulenme
                FROM ilan_goruntulenme_log l
                JOIN kullanici u ON u.kullaniciid = l.kullaniciid
                JOIN adres a     ON a.adresid = u.adresid
                WHERE l.ilanid = :top_ilan
                GROUP BY a.il ORDER BY goruntulenme DESC LIMIT 10;
                """, Expect.ok(), 0));
        l.add(new Scenario(E, "E9. İndeksli sorgu planı (EXPLAIN ANALYZE)",
                "En çok görüntülenen ilanın görüntülenme sayısı. Plan: Index Only Scan (ix_log_ilan_zaman), ~1 ms.",
                """
                SELECT ilanid AS top_ilan FROM ilan_goruntulenme_log GROUP BY ilanid ORDER BY count(*) DESC LIMIT 1 \\gset
                EXPLAIN ANALYZE
                SELECT count(*), max(goruntulenmezamani) FROM ilan_goruntulenme_log WHERE ilanid = :top_ilan;
                """, Expect.ok(), 0));
        l.add(new Scenario(E, "E10. Aynı sorgu indekssiz (DROP INDEX … ROLLBACK)",
                "İndeksler bir transaction içinde silinir, sorgu ölçülür, sonra ROLLBACK: PostgreSQL'de DDL de "
                        + "transaction'a dahildir, indeksler kaybolmaz. Plan: Seq Scan, onlarca kat yavaş.",
                """
                SELECT ilanid AS top_ilan FROM ilan_goruntulenme_log GROUP BY ilanid ORDER BY count(*) DESC LIMIT 1 \\gset
                BEGIN;
                DROP INDEX ix_log_ilan_zaman, ix_log_kullanici, ix_log_zaman;
                EXPLAIN ANALYZE
                SELECT count(*), max(goruntulenmezamani) FROM ilan_goruntulenme_log WHERE ilanid = :top_ilan;
                ROLLBACK;
                """, Expect.ok(), 0));
        l.add(new Scenario(E, "E11. İndeksler hâlâ yerinde",
                "E10'dan sonra: üç log indeksi duruyor.",
                """
                SELECT indexname, indexdef FROM pg_indexes WHERE indexname LIKE 'ix_log_%' ORDER BY 1;
                """, Expect.ok(), 0));

        // ------------------------------------------------------------------ G
        l.add(new Scenario(G, "G1. View listesi",
                "6 görüntü (db/05_views.sql). Sık kullanılan birleşimleri tek isimde toplar; analist rolü yalnızca bunları görür.",
                """
                SELECT table_name AS view, left(view_definition, 90) AS tanim_basi
                FROM information_schema.views WHERE table_schema = 'public' ORDER BY 1;
                """, Expect.ok(), 0));
        l.add(new Scenario(G, "G2. v_ilan_vitrini: yayındaki ilanlar",
                "İlan + kategori yolu (v_kategori_agaci) + konum + satıcı/mağaza + favori sayısı (alt sorgu).",
                "SELECT * FROM v_ilan_vitrini ORDER BY favori_sayisi DESC, ilanid LIMIT 25;\n", Expect.ok(), 0));
        l.add(new Scenario(G, "G3. v_siparis_ozet: bir alıcının siparişleri",
                "Sipariş + ilan + alıcı + satıcı + havuz + kargo tek satırda (5 tablo birleşimi).",
                """
                SELECT siparisid, siparisdurumu, toplamtutar, baslik, satici_email, havuz_durumu, kargodurumu
                FROM v_siparis_ozet WHERE alici_email = 'demo.alici@pazartr.com' ORDER BY siparistarihi DESC;
                """, Expect.ok(), 0));
        l.add(new Scenario(G, "G4. v_escrow_bekleyen: havuzda bekleyen para",
                "Yönetici → Escrow Havuzu ekranı doğrudan bu görüntüyü okur.",
                "SELECT * FROM v_escrow_bekleyen ORDER BY blokezamani LIMIT 25;\n", Expect.ok(), 0));
        l.add(new Scenario(G, "G5. v_cuzdan_ozet ve v_magaza_performans",
                "Cüzdan hareketlerinin türe göre toplamları (GROUP BY + FILTER) ve mağaza karnesi.",
                """
                SELECT * FROM v_cuzdan_ozet ORDER BY toplam_satis_geliri DESC LIMIT 10;
                SELECT * FROM v_magaza_performans ORDER BY ciro DESC LIMIT 10;
                """, Expect.ok(), 0));
        l.add(new Scenario(G, "G6. Roller ve giriş kullanıcıları",
                "Grup rolleri (NOLOGIN) ve uygulamanın bağlandığı giriş kullanıcıları. Uygulama penceresinin üstünde "
                        + "hangi veritabanı kullanıcısıyla bağlanıldığı yazar.",
                """
                SELECT r.rolname AS rol, r.rolcanlogin AS giris_yapabilir,
                       coalesce(string_agg(g.rolname, ', '), '') AS uye_oldugu_roller
                FROM pg_roles r
                LEFT JOIN pg_auth_members am ON am.member = r.oid
                LEFT JOIN pg_roles g ON g.oid = am.roleid
                WHERE r.rolname LIKE 'rol\\_%' OR r.rolname LIKE 'pazartr\\_%'
                GROUP BY r.rolname, r.rolcanlogin ORDER BY r.rolcanlogin, r.rolname;
                """, Expect.ok(), 0));
        l.add(new Scenario(G, "G7. Yetki tablosu (kim neye ne yapabilir)",
                "S = SELECT, I = INSERT, U = UPDATE, D = DELETE. Müşteri kategoriye yazamaz ve finansal kayıtları "
                        + "silemez; analist yalnızca view okur.",
                """
                SELECT c.relname AS nesne, CASE c.relkind WHEN 'v' THEN 'VIEW' ELSE 'TABLO' END AS tur,
                       max(x.y) FILTER (WHERE x.r = 'rol_yonetici') AS rol_yonetici,
                       max(x.y) FILTER (WHERE x.r = 'rol_musteri')  AS rol_musteri,
                       max(x.y) FILTER (WHERE x.r = 'rol_analist')  AS rol_analist
                FROM pg_class c
                JOIN pg_namespace n ON n.oid = c.relnamespace
                CROSS JOIN LATERAL (
                    SELECT r, coalesce(nullif(concat_ws(' ',
                               CASE WHEN has_table_privilege(r, c.oid, 'SELECT') THEN 'S' END,
                               CASE WHEN has_table_privilege(r, c.oid, 'INSERT') THEN 'I' END,
                               CASE WHEN has_table_privilege(r, c.oid, 'UPDATE') THEN 'U' END,
                               CASE WHEN has_table_privilege(r, c.oid, 'DELETE') THEN 'D' END), ''), '-') AS y
                    FROM unnest(ARRAY['rol_yonetici', 'rol_musteri', 'rol_analist']) AS r) x
                WHERE n.nspname = 'public' AND c.relkind IN ('r', 'v')
                GROUP BY c.relname, c.relkind ORDER BY tur, nesne;
                """, Expect.ok(), 0));
        l.add(new Scenario(G, "G8. Müşteri rolü kategori ağacını değiştiremez",
                "SET LOCAL ROLE ile bu transaction müşteri yetkileriyle çalışır. UPDATE yetkisi yok (REVOKE): "
                        + "permission denied (42501).",
                """
                BEGIN;
                SET LOCAL ROLE rol_musteri;
                UPDATE kategori SET kategoriadi = 'Deneme' WHERE kategoriid = 1;
                ROLLBACK;
                """, Expect.failsState("42501"), 0));
        l.add(new Scenario(G, "G9. Müşteri rolü finansal kayıt silemez",
                "DELETE yetkisi REVOKE edildi; trigger'a ulaşmadan yetki kontrolünde reddedilir.",
                """
                BEGIN;
                SET LOCAL ROLE rol_musteri;
                DELETE FROM cuzdan_hareketi WHERE hareketid = 1;
                ROLLBACK;
                """, Expect.failsState("42501"), 0));
        l.add(new Scenario(G, "G10. Analist ham tabloları okuyamaz",
                "rol_analist parola özetlerini, e-postaları içeren kullanici tablosunu göremez.",
                """
                BEGIN;
                SET LOCAL ROLE rol_analist;
                SELECT email, sifrehash FROM kullanici LIMIT 1;
                ROLLBACK;
                """, Expect.failsState("42501"), 0));
        l.add(new Scenario(G, "G11. Analist view'ları okuyabilir",
                "Aynı rol, özet veriyi görüntü üzerinden okur (view sahibinin yetkisiyle çalışır).",
                """
                BEGIN;
                SET LOCAL ROLE rol_analist;
                SELECT * FROM v_magaza_performans ORDER BY ciro DESC LIMIT 5;
                ROLLBACK;
                """, Expect.ok(), 0));
        l.add(new Scenario(G, "G12. REVOKE canlı: yetki geri alınınca erişim kesilir",
                "Transaction içinde REVOKE → analist aynı view'a artık erişemez → ROLLBACK ile yetki geri gelir "
                        + "(GRANT/REVOKE da transaction'a dahildir).",
                """
                BEGIN;
                REVOKE SELECT ON v_magaza_performans FROM rol_analist;
                SET LOCAL ROLE rol_analist;
                SELECT * FROM v_magaza_performans LIMIT 1;
                ROLLBACK;
                """, Expect.failsState("42501"), 0));

        // ------------------------------------------------------------------ F
        l.add(new Scenario(F, "F1. Bir kullanıcının cüzdan ekstresi",
                "demo.alici'nin tüm para hareketleri, en yeni üstte.",
                """
                SELECT h.islemzamani, h.harekettipi, h.tutar, h.siparisid
                FROM cuzdan_hareketi h JOIN kullanici_cuzdan c USING (cuzdanid) JOIN kullanici k USING (kullaniciid)
                WHERE k.email = 'demo.alici@pazartr.com' ORDER BY h.islemzamani DESC;
                """, Expect.ok(), 0));
        l.add(new Scenario(F, "F2. Havuzda bloke bekleyen para",
                "Escrow havuzunda şu an bekleyen sipariş sayısı ve toplam tutar.",
                """
                SELECT count(*) AS siparis, sum(s.toplamtutar) AS bloke_tl
                FROM havuz_hesabi h JOIN siparis s USING (siparisid) WHERE h.durum = 'Blokede';
                """, Expect.ok(), 0));
        l.add(new Scenario(F, "F3. Durumlarına göre siparişler",
                "Beş sipariş durumunun hepsi örnek veride var.",
                "SELECT siparisdurumu, count(*) FROM siparis GROUP BY 1 ORDER BY 2 DESC;\n", Expect.ok(), 0));
        l.add(new Scenario(F, "F4. Kategori ağacı (WITH RECURSIVE)",
                "Kendine referans veren kategori tablosu, tam yollarıyla.",
                """
                WITH RECURSIVE t AS (
                  SELECT kategoriid, kategoriadi::text AS yol FROM kategori WHERE ustkategoriid IS NULL
                  UNION ALL
                  SELECT k.kategoriid, t.yol || ' > ' || k.kategoriadi FROM kategori k JOIN t ON k.ustkategoriid = t.kategoriid)
                SELECT * FROM t ORDER BY yol;
                """, Expect.ok(), 0));
        l.add(new Scenario(F, "F5. Tablo ve indeks boyutları",
                "Büyük log tablosu ve indekslerinin diskteki boyutu.",
                """
                SELECT relname, pg_size_pretty(pg_total_relation_size(oid)) AS boyut FROM pg_class
                WHERE relname LIKE 'ilan_goruntulenme_log%' OR relname LIKE 'ix_log_%' ORDER BY 1;
                """, Expect.ok(), 0));
        l.add(new Scenario(F, "F6. psql komutları yardımı (\\?)",
                "Bu konsolda kullanılabilen psql komutları.", "\\?", Expect.ok(), 0));
        return l;
    }
}
