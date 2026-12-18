package tr.pazartr.service;

import tr.pazartr.db.Database;
import tr.pazartr.db.TableData;

/** Common 1.2 Mesajlar (Kaan, B6): per-listing conversations, reply, mark as read. */
public final class MessageService {

    private final Database db;

    public MessageService(Database db) {
        this.db = db;
    }

    /** One row per (listing, other party) with last message time and unread count. */
    public TableData conversations(int userId) {
        return db.table("""
                WITH m AS (
                    SELECT ilanid, CASE WHEN gondericiid = ? THEN aliciid ELSE gondericiid END AS karsi,
                           gonderimzamani, icerik, (aliciid = ? AND NOT okundumu) AS okunmamis
                    FROM mesaj WHERE gondericiid = ? OR aliciid = ?
                )
                SELECT m.ilanid AS "İlan No", m.karsi AS "Kişi No", i.baslik AS "İlan",
                       u.ad || ' ' || u.soyad AS "Kişi", count(*) AS "Mesaj",
                       count(*) FILTER (WHERE m.okunmamis) AS "Okunmamış",
                       max(m.gonderimzamani) AS "Son Mesaj"
                FROM m JOIN ilan i ON i.ilanid = m.ilanid JOIN kullanici u ON u.kullaniciid = m.karsi
                GROUP BY m.ilanid, m.karsi, i.baslik, u.ad, u.soyad
                ORDER BY max(m.gonderimzamani) DESC
                """, userId, userId, userId, userId);
    }

    public TableData thread(int userId, int ilanId, int otherId) {
        return db.table("""
                SELECT mesajid AS "No", gonderimzamani AS "Zaman",
                       CASE WHEN gondericiid = ? THEN 'Ben' ELSE u.ad END AS "Gönderen",
                       icerik AS "Mesaj", okundumu AS "Okundu"
                FROM mesaj JOIN kullanici u ON u.kullaniciid = mesaj.gondericiid
                WHERE ilanid = ? AND ((gondericiid = ? AND aliciid = ?) OR (gondericiid = ? AND aliciid = ?))
                ORDER BY gonderimzamani
                """, userId, ilanId, userId, otherId, otherId, userId);
    }

    public void markThreadRead(int userId, int ilanId, int otherId) {
        db.update("UPDATE mesaj SET okundumu = true WHERE ilanid = ? AND gondericiid = ? AND aliciid = ? AND NOT okundumu",
                ilanId, otherId, userId);
    }

    public void send(int fromId, int toId, int ilanId, String text) {
        if (Models.blank(text)) throw new BusinessException("Mesaj boş olamaz.");
        if (text.length() > 2000) throw new BusinessException("Mesaj en fazla 2000 karakter olabilir.");
        if (fromId == toId) throw new BusinessException("Kendinize mesaj gönderemezsiniz.");
        db.update("INSERT INTO mesaj (ilanid, gondericiid, aliciid, icerik) VALUES (?, ?, ?, ?)",
                ilanId, fromId, toId, text.strip());
    }

    public long unreadCount(int userId) {
        return ((Number) db.table("SELECT count(*) FROM mesaj WHERE aliciid = ? AND NOT okundumu", userId).scalar())
                .longValue();
    }
}
