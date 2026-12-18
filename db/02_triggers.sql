-- =====================================================================
-- PazarTR: triggers and business-rule enforcement
-- Owner: Nuh (Workflow A2)
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1) Price history + "FiyatDegisti" notifications   (report 3.5, 4.3)
-- ---------------------------------------------------------------------
CREATE FUNCTION fn_ilan_fiyat_degisti() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO fiyat_gecmisi (ilanid, eskifiyat, yenifiyat)
    VALUES (NEW.ilanid, OLD.fiyat, NEW.fiyat);

    INSERT INTO bildirim (kullaniciid, ilanid, bildirimtipi, mesaj)
    SELECT f.kullaniciid, NEW.ilanid, 'FiyatDegisti',
           format('"%s" ilanının fiyatı %s TL''den %s TL''ye %s.',
                  left(NEW.baslik, 120), OLD.fiyat, NEW.fiyat,
                  CASE WHEN NEW.fiyat < OLD.fiyat THEN 'düştü' ELSE 'yükseldi' END)
    FROM favori_listesi f
    WHERE f.ilanid = NEW.ilanid;
    RETURN NULL;
END $$;

CREATE TRIGGER trg_ilan_fiyat_degisti
AFTER UPDATE OF fiyat ON ilan
FOR EACH ROW WHEN (OLD.fiyat IS DISTINCT FROM NEW.fiyat)
EXECUTE FUNCTION fn_ilan_fiyat_degisti();

-- A sold listing's price is frozen (its orders/reports refer to it).
CREATE FUNCTION fn_ilan_fiyat_kontrol() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.durum = 'Satildi' THEN
        RAISE EXCEPTION 'Satılmış ilanın fiyatı değiştirilemez (ilan %).', OLD.ilanid
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER trg_ilan_fiyat_kontrol
BEFORE UPDATE OF fiyat ON ilan
FOR EACH ROW WHEN (OLD.fiyat IS DISTINCT FROM NEW.fiyat)
EXECUTE FUNCTION fn_ilan_fiyat_kontrol();

-- ---------------------------------------------------------------------
-- 2) "IlanSatildi" / "IlanYayindanKalkti" notifications to favouriters
-- ---------------------------------------------------------------------
CREATE FUNCTION fn_ilan_durum_degisti() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    v_tip bildirim_tipi;
    v_msg text;
BEGIN
    IF NEW.durum = 'Satildi' THEN
        v_tip := 'IlanSatildi';
        v_msg := format('Favorinizdeki "%s" ilanı satıldı.', left(NEW.baslik, 150));
    ELSIF NEW.durum = 'Pasif' THEN
        v_tip := 'IlanYayindanKalkti';
        v_msg := format('Favorinizdeki "%s" ilanı yayından kaldırıldı.', left(NEW.baslik, 150));
    ELSE
        RETURN NULL;                       -- back to Yayinda: no notification type exists
    END IF;

    INSERT INTO bildirim (kullaniciid, ilanid, bildirimtipi, mesaj)
    SELECT f.kullaniciid, NEW.ilanid, v_tip, v_msg
    FROM favori_listesi f
    WHERE f.ilanid = NEW.ilanid;
    RETURN NULL;
END $$;

CREATE TRIGGER trg_ilan_durum_degisti
AFTER UPDATE OF durum ON ilan
FOR EACH ROW WHEN (OLD.durum IS DISTINCT FROM NEW.durum)
EXECUTE FUNCTION fn_ilan_durum_degisti();

-- ---------------------------------------------------------------------
-- 3) Specialization: disjoint (d) + total, decided by IlanTipi   (report 2.2(3))
-- ---------------------------------------------------------------------
-- 3a) A subtype row may only be attached to an ILAN of the matching type (disjoint)
CREATE FUNCTION fn_alt_tip_kontrol() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    v_tip ilan_tipi;
BEGIN
    SELECT ilantipi INTO v_tip FROM ilan WHERE ilanid = NEW.ilanid;
    IF v_tip IS DISTINCT FROM TG_ARGV[0]::ilan_tipi THEN
        RAISE EXCEPTION 'İlan % tipi "%" olduğu için % tablosuna eklenemez.',
            NEW.ilanid, v_tip, TG_TABLE_NAME USING ERRCODE = 'check_violation';
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER trg_vasita_tip   BEFORE INSERT OR UPDATE OF ilanid ON vasita_ilani
FOR EACH ROW EXECUTE FUNCTION fn_alt_tip_kontrol('Vasita');
CREATE TRIGGER trg_emlak_tip    BEFORE INSERT OR UPDATE OF ilanid ON emlak_ilani
FOR EACH ROW EXECUTE FUNCTION fn_alt_tip_kontrol('Emlak');
CREATE TRIGGER trg_ikinciel_tip BEFORE INSERT OR UPDATE OF ilanid ON ikinci_el_ilani
FOR EACH ROW EXECUTE FUNCTION fn_alt_tip_kontrol('IkinciEl');

-- 3b) IlanTipi cannot change after creation
CREATE FUNCTION fn_ilan_tip_sabit() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'İlan tipi değiştirilemez (ilan %).', OLD.ilanid USING ERRCODE = 'check_violation';
END $$;

CREATE TRIGGER trg_ilan_tip_sabit
BEFORE UPDATE OF ilantipi ON ilan
FOR EACH ROW WHEN (OLD.ilantipi IS DISTINCT FROM NEW.ilantipi)
EXECUTE FUNCTION fn_ilan_tip_sabit();

-- 3c) Totality: at COMMIT every ILAN must have its subtype row.
--     DEFERRABLE INITIALLY DEFERRED lets ILAN and the subtype row be
--     inserted one after the other in the same transaction.
CREATE FUNCTION fn_ilan_alt_tip_var() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    v_id  integer := CASE WHEN TG_TABLE_NAME = 'ilan' THEN NEW.ilanid ELSE OLD.ilanid END;
    v_tip ilan_tipi;
    v_var boolean;
BEGIN
    SELECT ilantipi INTO v_tip FROM ilan WHERE ilanid = v_id;
    IF NOT FOUND THEN
        RETURN NULL;                       -- ILAN itself was deleted (cascade): fine
    END IF;
    v_var := CASE v_tip
        WHEN 'Vasita'   THEN EXISTS (SELECT 1 FROM vasita_ilani    WHERE ilanid = v_id)
        WHEN 'Emlak'    THEN EXISTS (SELECT 1 FROM emlak_ilani     WHERE ilanid = v_id)
        WHEN 'IkinciEl' THEN EXISTS (SELECT 1 FROM ikinci_el_ilani WHERE ilanid = v_id)
    END;
    IF NOT v_var THEN
        RAISE EXCEPTION 'İlan % (%) için alt tablo kaydı yok: özelleştirme tam (total) olmalı.',
            v_id, v_tip USING ERRCODE = 'check_violation';
    END IF;
    RETURN NULL;
END $$;

CREATE CONSTRAINT TRIGGER trg_ilan_total AFTER INSERT ON ilan
DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION fn_ilan_alt_tip_var();
CREATE CONSTRAINT TRIGGER trg_vasita_total AFTER DELETE ON vasita_ilani
DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION fn_ilan_alt_tip_var();
CREATE CONSTRAINT TRIGGER trg_emlak_total AFTER DELETE ON emlak_ilani
DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION fn_ilan_alt_tip_var();
CREATE CONSTRAINT TRIGGER trg_ikinciel_total AFTER DELETE ON ikinci_el_ilani
DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION fn_ilan_alt_tip_var();

-- ---------------------------------------------------------------------
-- 4) Category tree: no cycles (CHECK in 01 only blocks the direct self-reference)
-- ---------------------------------------------------------------------
CREATE FUNCTION fn_kategori_dongu() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.ustkategoriid IS NOT NULL AND EXISTS (
        WITH RECURSIVE ata AS (
            SELECT kategoriid, ustkategoriid FROM kategori WHERE kategoriid = NEW.ustkategoriid
            UNION
            SELECT k.kategoriid, k.ustkategoriid FROM kategori k JOIN ata a ON k.kategoriid = a.ustkategoriid
        )
        SELECT 1 FROM ata WHERE kategoriid = NEW.kategoriid
    ) THEN
        RAISE EXCEPTION 'Kategori % kendi alt kategorisinin altına taşınamaz (döngü).', NEW.kategoriid
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER trg_kategori_dongu
BEFORE INSERT OR UPDATE OF ustkategoriid ON kategori
FOR EACH ROW EXECUTE FUNCTION fn_kategori_dongu();

-- ---------------------------------------------------------------------
-- 5) "İlan sahibinin kendi ilanını görüntülemesi kaydedilmez."
--    Silently skips the row (also protects bulk loads).
-- ---------------------------------------------------------------------
CREATE FUNCTION fn_log_sahip_atla() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF EXISTS (SELECT 1 FROM ilan WHERE ilanid = NEW.ilanid AND kullaniciid = NEW.kullaniciid) THEN
        RETURN NULL;
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER trg_log_sahip_atla
BEFORE INSERT ON ilan_goruntulenme_log
FOR EACH ROW EXECUTE FUNCTION fn_log_sahip_atla();

-- ---------------------------------------------------------------------
-- 6) Financial records can never be deleted   (report 3.6)
-- ---------------------------------------------------------------------
CREATE FUNCTION fn_finansal_silinemez() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION '% tablosundaki kayıtlar finansal kayıt olduğundan silinemez.', TG_TABLE_NAME
        USING ERRCODE = 'restrict_violation';
END $$;

CREATE TRIGGER trg_siparis_silinemez  BEFORE DELETE ON siparis
FOR EACH ROW EXECUTE FUNCTION fn_finansal_silinemez();
CREATE TRIGGER trg_havuz_silinemez    BEFORE DELETE ON havuz_hesabi
FOR EACH ROW EXECUTE FUNCTION fn_finansal_silinemez();
CREATE TRIGGER trg_kargo_silinemez    BEFORE DELETE ON kargo_takip
FOR EACH ROW EXECUTE FUNCTION fn_finansal_silinemez();
CREATE TRIGGER trg_hareket_silinemez  BEFORE DELETE ON cuzdan_hareketi
FOR EACH ROW EXECUTE FUNCTION fn_finansal_silinemez();

-- ---------------------------------------------------------------------
-- 7) Order sanity: buyer is not the seller; Param Güvende must be on
-- ---------------------------------------------------------------------
CREATE FUNCTION fn_siparis_kontrol() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    v_satici integer;
    v_pg     boolean;
BEGIN
    SELECT i.kullaniciid, e.paramguvendeaktifmi INTO v_satici, v_pg
    FROM ilan i JOIN ikinci_el_ilani e ON e.ilanid = i.ilanid
    WHERE i.ilanid = NEW.ilanid;

    IF v_satici = NEW.aliciid THEN
        RAISE EXCEPTION 'Kullanıcı kendi ilanını satın alamaz.' USING ERRCODE = 'check_violation';
    END IF;
    IF NOT v_pg THEN
        RAISE EXCEPTION 'Bu ilanda Param Güvende kapalı.' USING ERRCODE = 'check_violation';
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER trg_siparis_kontrol
BEFORE INSERT ON siparis
FOR EACH ROW EXECUTE FUNCTION fn_siparis_kontrol();

-- ---------------------------------------------------------------------
-- 8) Only users with Rol = 'Magaza' can have a MAGAZA row
-- ---------------------------------------------------------------------
CREATE FUNCTION fn_magaza_rol() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM kullanici WHERE kullaniciid = NEW.kullaniciid AND rol = 'Magaza') THEN
        RAISE EXCEPTION 'Mağaza kaydı yalnızca Magaza rolündeki kullanıcıya açılabilir.'
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER trg_magaza_rol
BEFORE INSERT OR UPDATE OF kullaniciid ON magaza
FOR EACH ROW EXECUTE FUNCTION fn_magaza_rol();

-- ---------------------------------------------------------------------
-- 9) Wallet "last updated" timestamp
-- ---------------------------------------------------------------------
CREATE FUNCTION fn_cuzdan_zaman() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    NEW.guncellenmezamani := now();
    RETURN NEW;
END $$;

CREATE TRIGGER trg_cuzdan_zaman
BEFORE UPDATE OF bakiye ON kullanici_cuzdan
FOR EACH ROW EXECUTE FUNCTION fn_cuzdan_zaman();
