-- =====================================================================
-- PazarTR: workload indexes (Kaan, B3)
-- Each index names the menu / query it serves. The three ix_log_* indexes
-- are the ones compared "indexed vs. non-indexed" in Admin 4.3.
-- =====================================================================

-- ILAN_GORUNTULENME_LOG (250k+ rows)
-- 4.3 "ilanı görüntüleyenler" (WHERE ilanid = ? AND zaman BETWEEN ...), 6) fiyat düşüşü ±7 gün,
-- 3.4 per-listing viewer counts
CREATE INDEX ix_log_ilan_zaman ON ilan_goruntulenme_log (ilanid, goruntulenmezamani);
-- a user's own view history + FK ON DELETE CASCADE from KULLANICI
CREATE INDEX ix_log_kullanici  ON ilan_goruntulenme_log (kullaniciid);
-- time-window reports (last N days, per device)
CREATE INDEX ix_log_zaman      ON ilan_goruntulenme_log (goruntulenmezamani);

-- 2.1 search: category + status, location, price, newest first
CREATE INDEX ix_ilan_kategori_durum ON ilan (kategoriid, durum);
CREATE INDEX ix_ilan_durum_tarih    ON ilan (durum, olusturmatarihi DESC);
CREATE INDEX ix_ilan_durum_fiyat    ON ilan (durum, fiyat);
CREATE INDEX ix_adres_konum         ON adres (il, ilce, mahalle);
CREATE INDEX ix_vasita_marka_model  ON vasita_ilani (marka, model);

-- analytics on orders by date
CREATE INDEX ix_siparis_tarih ON siparis (siparistarihi);
