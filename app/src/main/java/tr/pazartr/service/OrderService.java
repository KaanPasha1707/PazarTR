package tr.pazartr.service;

import static tr.pazartr.db.Database.execute;
import static tr.pazartr.db.Database.queryInt;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import tr.pazartr.db.Database;
import tr.pazartr.db.TableData;

/**
 * "Param Güvende" (escrow) order life cycle (Nuh: A6, A7, A10, A11).
 *
 * <pre>
 *  purchase ──► Odendi_TeslimBekliyor ──ship (Kargo)──► Kargolandi ──cargo delivered──► TeslimEdildi
 *                    │  (Elden)                              │                              │
 *                    └──────────── confirmDelivery ──────────┴──────────────────────────────┴──► Tamamlandi
 *  admin refund from any non-final state ─────────────────────────────────────────────────────► Iptal
 * </pre>
 * Every method that changes money runs inside {@link Database#tx}: all steps commit together or
 * none do.
 */
public final class OrderService {

    private final Database db;

    public OrderService(Database db) {
        this.db = db;
    }

    // =====================================================================
    // 2.2  "Param Güvende ile Al"
    // =====================================================================

    /**
     * Steps (report 4.2): lock listing and check it is still for sale -> check and debit the buyer's
     * balance -> create the order -> block the amount in HAVUZ_HESABI -> 'Bloke' wallet movement
     * -> listing becomes Satildi. One transaction.
     *
     * <p>Concurrency: {@code SELECT ... FOR UPDATE} on the ILAN row makes a second buyer wait until
     * the first transaction ends. PostgreSQL then re-reads the row, the second buyer sees
     * {@code durum = 'Satildi'} and gets a BusinessException (ROLLBACK). The partial unique index
     * {@code uq_siparis_aktif_ilan} is a second safety net.
     *
     * @return the new SiparisID
     */
    public int purchase(int buyerId, int ilanId, String teslimatTipi) {
        if (!"Kargo".equals(teslimatTipi) && !"Elden".equals(teslimatTipi)) {
            throw new BusinessException("Teslimat şekli Kargo veya Elden olmalı.");
        }
        return db.tx(c -> {
            // 1) lock the listing row and check it is still for sale
            BigDecimal fiyat;
            try (PreparedStatement ps = Database.prepare(c, """
                    SELECT i.durum, i.fiyat, i.kullaniciid, i.ilantipi, e.paramguvendeaktifmi
                    FROM ilan i LEFT JOIN ikinci_el_ilani e ON e.ilanid = i.ilanid
                    WHERE i.ilanid = ?
                    FOR UPDATE OF i
                    """, ilanId);
                 ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new BusinessException("İlan bulunamadı.");
                if (!"IkinciEl".equals(rs.getString("ilantipi")))
                    throw new BusinessException("Param Güvende yalnızca İkinci El ilanlarında kullanılabilir.");
                if (!rs.getBoolean("paramguvendeaktifmi"))
                    throw new BusinessException("Satıcı bu ilanda Param Güvende'yi kapatmış.");
                if (rs.getInt("kullaniciid") == buyerId)
                    throw new BusinessException("Kendi ilanınızı satın alamazsınız.");
                if (!"Yayinda".equals(rs.getString("durum")))
                    throw new BusinessException("İlan artık satışta değil (durum: " + rs.getString("durum") + ").");
                fiyat = rs.getBigDecimal("fiyat");
            }

            // 2) check + debit the buyer's balance in one statement (row is locked by UPDATE)
            Integer cuzdanId = queryInt(c, """
                    UPDATE kullanici_cuzdan SET bakiye = bakiye - ?
                    WHERE kullaniciid = ? AND bakiye >= ?
                    RETURNING cuzdanid
                    """, fiyat, buyerId, fiyat);
            if (cuzdanId == null) {
                throw new BusinessException("Bakiyeniz yetersiz. Gerekli tutar: " + fiyat + " TL.");
            }

            // 3) order
            int siparisId = queryInt(c, """
                    INSERT INTO siparis (ilanid, aliciid, teslimattipi, toplamtutar)
                    VALUES (?, ?, ?, ?) RETURNING siparisid
                    """, ilanId, buyerId, teslimatTipi, fiyat);

            // 4) block in the escrow pool
            execute(c, "INSERT INTO havuz_hesabi (siparisid) VALUES (?)", siparisId);

            // 5) wallet movement
            execute(c, "INSERT INTO cuzdan_hareketi (cuzdanid, siparisid, harekettipi, tutar) VALUES (?, ?, 'Bloke', ?)",
                    cuzdanId, siparisId, fiyat);

            // 6) listing sold (trigger notifies users who favourited it)
            execute(c, "UPDATE ilan SET durum = 'Satildi' WHERE ilanid = ?", ilanId);
            return siparisId;
        });
    }

    // =====================================================================
    // 2.3  Siparişlerim ve Kargo Takip
    // =====================================================================

    public TableData myOrders(int buyerId) {
        return db.table("""
                SELECT s.siparisid AS "Sipariş", i.baslik AS "İlan", s.toplamtutar AS "Tutar",
                       s.teslimattipi AS "Teslimat", s.siparisdurumu AS "Durum", s.siparistarihi AS "Tarih",
                       k.kargofirmasi AS "Kargo", k.takipkodu AS "Takip Kodu", k.kargodurumu AS "Kargo Durumu",
                       h.durum AS "Havuz",
                       CASE s.teslimattipi
                            WHEN 'Kargo' THEN ab.mahalle || ', ' || ab.ilce || '/' || ab.il
                            ELSE ai.mahalle || ', ' || ai.ilce || '/' || ai.il END AS "Teslim Adresi"
                FROM siparis s
                JOIN ilan i            ON i.ilanid = s.ilanid
                JOIN havuz_hesabi h    ON h.siparisid = s.siparisid
                JOIN kullanici alici   ON alici.kullaniciid = s.aliciid
                JOIN adres ab          ON ab.adresid = alici.adresid
                JOIN adres ai          ON ai.adresid = i.adresid
                LEFT JOIN kargo_takip k ON k.siparisid = s.siparisid
                WHERE s.aliciid = ?
                ORDER BY s.siparistarihi DESC
                """, buyerId);
    }

    /**
     * Buyer presses "Onayla" (Transaction): seller's balance += amount, 'SaticiyaAktarim' movement,
     * pool -> SaticiyaAktarildi, order -> Tamamlandi (and an open cargo record -> TeslimEdildi).
     */
    public void confirmDelivery(int buyerId, int siparisId) {
        db.tx(c -> {
            Order o = lockOrder(c, siparisId);
            if (o.aliciId != buyerId) throw new BusinessException("Bu sipariş size ait değil.");
            switch (o.durum) {
                case "Tamamlandi" -> throw new BusinessException("Sipariş zaten tamamlanmış.");
                case "Iptal" -> throw new BusinessException("İptal edilmiş sipariş onaylanamaz.");
                case "Odendi_TeslimBekliyor" -> {
                    if (o.teslimat.equals("Kargo"))
                        throw new BusinessException("Satıcı ürünü henüz kargoya vermedi.");
                }
                default -> { /* Kargolandi / TeslimEdildi: ok */ }
            }
            lockBlockedPool(c, siparisId);

            int saticiCuzdan = queryInt(c, """
                    UPDATE kullanici_cuzdan SET bakiye = bakiye + ? WHERE kullaniciid = ? RETURNING cuzdanid
                    """, o.tutar, o.saticiId);
            execute(c, "INSERT INTO cuzdan_hareketi (cuzdanid, siparisid, harekettipi, tutar) VALUES (?, ?, 'SaticiyaAktarim', ?)",
                    saticiCuzdan, siparisId, o.tutar);
            execute(c, "UPDATE havuz_hesabi SET durum = 'SaticiyaAktarildi', cozulmezamani = now() WHERE siparisid = ?",
                    siparisId);
            execute(c, "UPDATE siparis SET siparisdurumu = 'Tamamlandi' WHERE siparisid = ?", siparisId);
            execute(c, """
                    UPDATE kargo_takip SET kargodurumu = 'TeslimEdildi', teslimtarihi = now()
                    WHERE siparisid = ? AND kargodurumu <> 'TeslimEdildi'
                    """, siparisId);
            return null;
        });
    }

    // =====================================================================
    // 3.3  Gelen Siparişler ve Kargo Girişi
    // =====================================================================

    public TableData incomingOrders(int sellerId) {
        return db.table("""
                SELECT s.siparisid AS "Sipariş", i.baslik AS "İlan", s.toplamtutar AS "Tutar",
                       alici.ad || ' ' || alici.soyad AS "Alıcı", s.teslimattipi AS "Teslimat",
                       s.siparisdurumu AS "Durum", s.siparistarihi AS "Tarih",
                       k.kargofirmasi AS "Kargo", k.takipkodu AS "Takip Kodu", k.kargodurumu AS "Kargo Durumu",
                       CASE s.teslimattipi
                            WHEN 'Kargo' THEN ab.acikadres || ', ' || ab.mahalle || ', ' || ab.ilce || '/' || ab.il
                            ELSE 'Elden: ' || ai.mahalle || ', ' || ai.ilce || '/' || ai.il END AS "Teslim Adresi"
                FROM siparis s
                JOIN ilan i           ON i.ilanid = s.ilanid
                JOIN kullanici alici  ON alici.kullaniciid = s.aliciid
                JOIN adres ab         ON ab.adresid = alici.adresid
                JOIN adres ai         ON ai.adresid = i.adresid
                LEFT JOIN kargo_takip k ON k.siparisid = s.siparisid
                WHERE i.kullaniciid = ?
                ORDER BY (s.siparisdurumu = 'Odendi_TeslimBekliyor') DESC, s.siparistarihi DESC
                """, sellerId);
    }

    /** Seller hands the parcel to the carrier (Transaction): KARGO_TAKIP row + order -> Kargolandi. */
    public void ship(int sellerId, int siparisId, String kargoFirmasi, String takipKodu) {
        if (Models.blank(kargoFirmasi) || Models.blank(takipKodu))
            throw new BusinessException("Kargo firması ve takip kodu zorunludur.");
        db.tx(c -> {
            Order o = lockOrder(c, siparisId);
            if (o.saticiId != sellerId) throw new BusinessException("Bu sipariş sizin ilanınıza ait değil.");
            if (!o.teslimat.equals("Kargo")) throw new BusinessException("Elden teslim siparişinde kargo girilmez.");
            if (!o.durum.equals("Odendi_TeslimBekliyor"))
                throw new BusinessException("Yalnızca teslim bekleyen sipariş kargolanabilir (durum: " + o.durum + ").");
            execute(c, "INSERT INTO kargo_takip (siparisid, kargofirmasi, takipkodu) VALUES (?, ?, ?)",
                    siparisId, kargoFirmasi.strip(), takipKodu.strip());
            execute(c, "UPDATE siparis SET siparisdurumu = 'Kargolandi' WHERE siparisid = ?", siparisId);
            return null;
        });
    }

    /** Cargo status forward-only: Yolda -> DagitimaCikti -> TeslimEdildi (order -> TeslimEdildi). */
    public void updateCargoStatus(int sellerId, int siparisId, String newStatus) {
        db.tx(c -> {
            Order o = lockOrder(c, siparisId);
            if (o.saticiId != sellerId) throw new BusinessException("Bu sipariş sizin ilanınıza ait değil.");
            if (!o.durum.equals("Kargolandi"))
                throw new BusinessException("Kargo durumu yalnızca 'Kargolandi' siparişlerde güncellenir.");
            String current = (String) Database.query(c,
                    "SELECT kargodurumu FROM kargo_takip WHERE siparisid = ? FOR UPDATE", siparisId).scalar();
            int from = cargoRank(current);
            int to = cargoRank(newStatus);
            if (to <= from) throw new BusinessException("Kargo durumu yalnızca ileri alınabilir (" + current + " → " + newStatus + ").");
            execute(c, """
                    UPDATE kargo_takip SET kargodurumu = ?,
                           teslimtarihi = CASE WHEN ? = 'TeslimEdildi' THEN now() END
                    WHERE siparisid = ?
                    """, newStatus, newStatus, siparisId);
            if (newStatus.equals("TeslimEdildi")) {
                execute(c, "UPDATE siparis SET siparisdurumu = 'TeslimEdildi' WHERE siparisid = ?", siparisId);
            }
            return null;
        });
    }

    // =====================================================================
    // 4.2  Escrow yönetimi: iade (Admin)
    // =====================================================================

    /** Blocked amounts, oldest first, with how long they have been waiting (view v_escrow_bekleyen). */
    public TableData pendingEscrow() {
        return db.table("""
                SELECT siparisid AS "Sipariş", havuzid AS "Havuz", baslik AS "İlan",
                       toplamtutar AS "Bloke Tutar", siparisdurumu AS "Sipariş Durumu",
                       alici AS "Alıcı", satici AS "Satıcı",
                       blokezamani AS "Bloke Zamanı", bloke_gun AS "Bloke Gün"
                FROM v_escrow_bekleyen
                ORDER BY blokezamani
                """);
    }

    public BigDecimal totalBlocked() {
        Object v = db.table("""
                SELECT coalesce(sum(s.toplamtutar), 0) FROM havuz_hesabi h
                JOIN siparis s ON s.siparisid = h.siparisid WHERE h.durum = 'Blokede'
                """).scalar();
        return (BigDecimal) v;
    }

    /**
     * Refund (Transaction): buyer balance += amount, 'Iade' movement, pool -> AliciyaIadeEdildi,
     * order -> Iptal, listing back to Yayinda.
     */
    public void refund(int siparisId) {
        db.tx(c -> {
            Order o = lockOrder(c, siparisId);
            if (o.durum.equals("Tamamlandi") || o.durum.equals("Iptal"))
                throw new BusinessException("Sipariş " + o.durum + " durumunda, iade yapılamaz.");
            lockBlockedPool(c, siparisId);
            int aliciCuzdan = queryInt(c,
                    "UPDATE kullanici_cuzdan SET bakiye = bakiye + ? WHERE kullaniciid = ? RETURNING cuzdanid",
                    o.tutar, o.aliciId);
            execute(c, "INSERT INTO cuzdan_hareketi (cuzdanid, siparisid, harekettipi, tutar) VALUES (?, ?, 'Iade', ?)",
                    aliciCuzdan, siparisId, o.tutar);
            execute(c, "UPDATE havuz_hesabi SET durum = 'AliciyaIadeEdildi', cozulmezamani = now() WHERE siparisid = ?",
                    siparisId);
            execute(c, "UPDATE siparis SET siparisdurumu = 'Iptal' WHERE siparisid = ?", siparisId);
            execute(c, "UPDATE ilan SET durum = 'Yayinda' WHERE ilanid = ? AND durum = 'Satildi'", o.ilanId);
            return null;
        });
    }

    // =====================================================================
    // helpers
    // =====================================================================

    private record Order(int ilanId, int aliciId, int saticiId, String teslimat, String durum, BigDecimal tutar) {
    }

    /** Locks the order row (FOR UPDATE) so two state changes on one order cannot interleave. */
    private static Order lockOrder(Connection c, int siparisId) throws SQLException {
        try (PreparedStatement ps = Database.prepare(c, """
                SELECT s.ilanid, s.aliciid, i.kullaniciid AS saticiid, s.teslimattipi, s.siparisdurumu, s.toplamtutar
                FROM siparis s JOIN ilan i ON i.ilanid = s.ilanid
                WHERE s.siparisid = ?
                FOR UPDATE OF s
                """, siparisId);
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) throw new BusinessException("Sipariş bulunamadı.");
            return new Order(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getString(4), rs.getString(5),
                    rs.getBigDecimal(6));
        }
    }

    private static void lockBlockedPool(Connection c, int siparisId) throws SQLException {
        Object durum = Database.query(c, "SELECT durum FROM havuz_hesabi WHERE siparisid = ? FOR UPDATE", siparisId).scalar();
        if (!"Blokede".equals(durum)) {
            throw new BusinessException("Havuzdaki tutar zaten çözülmüş (durum: " + durum + ").");
        }
    }

    private static int cargoRank(String s) {
        return switch (s) {
            case "Yolda" -> 0;
            case "DagitimaCikti" -> 1;
            case "TeslimEdildi" -> 2;
            default -> throw new BusinessException("Geçersiz kargo durumu: " + s);
        };
    }
}
