-- =====================================================================
-- PazarTR: reference data needed even without synthetic data
-- Owner: Nuh. Category tree (report 3.3) + one admin account.
-- Root IDs 1/2/3 map to IlanTipi Vasita/Emlak/IkinciEl (used by the app).
-- =====================================================================

INSERT INTO kategori (kategoriid, ustkategoriid, kategoriadi) VALUES
 (1, NULL, 'Vasıta'),
 (2, NULL, 'Emlak'),
 (3, NULL, 'İkinci El ve Sıfır Alışveriş'),
 -- Vasıta
 (10, 1, 'Otomobil'), (11, 10, 'Sedan'), (12, 10, 'Hatchback'), (13, 10, 'Station Wagon'),
 (14, 1, 'Arazi, SUV & Pickup'), (15, 1, 'Motosiklet'), (16, 1, 'Ticari Araç'),
 -- Emlak
 (20, 2, 'Konut'), (21, 20, 'Daire'), (22, 20, 'Müstakil Ev'), (23, 20, 'Villa'),
 (24, 2, 'İşyeri'), (25, 24, 'Dükkan & Mağaza'), (26, 24, 'Ofis'), (27, 2, 'Arsa'),
 -- İkinci El
 (30, 3, 'Elektronik'), (31, 30, 'Cep Telefonu'), (32, 30, 'Bilgisayar'), (33, 30, 'Televizyon'),
 (34, 30, 'Oyun Konsolu'), (35, 3, 'Ev & Yaşam'), (36, 35, 'Mobilya'), (37, 35, 'Beyaz Eşya'),
 (38, 3, 'Spor & Outdoor'), (39, 38, 'Bisiklet'), (40, 3, 'Giyim & Aksesuar'), (41, 3, 'Kitap, Müzik & Hobi');

SELECT setval(pg_get_serial_sequence('kategori', 'kategoriid'), (SELECT max(kategoriid) FROM kategori));

-- Admin account. Login: admin@pazartr.com / Admin123!  (PBKDF2-SHA256, see PasswordHasher.java)
WITH a AS (
    INSERT INTO adres (il, ilce, mahalle, acikadres)
    VALUES ('Ankara', 'Çankaya', 'Kızılay Mah', 'Atatürk Blv. No:1')
    RETURNING adresid
), k AS (
    INSERT INTO kullanici (adresid, ad, soyad, email, telefon, sifrehash, rol)
    SELECT adresid, 'Sistem', 'Yöneticisi', 'admin@pazartr.com', '05000000000',
           'pbkdf2_sha256$100000$UGF6YXJUUi1hZG1pbi0wMQ==$u9cHhUwoBjl5Rc5SIX/sYYWuS1QV/anKGtxuFuDhPGo=',
           'Admin'
    FROM a
    RETURNING kullaniciid
)
INSERT INTO kullanici_cuzdan (kullaniciid) SELECT kullaniciid FROM k;
