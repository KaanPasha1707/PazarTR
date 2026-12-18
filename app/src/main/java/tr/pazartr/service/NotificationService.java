package tr.pazartr.service;

import tr.pazartr.db.Database;
import tr.pazartr.db.TableData;

/** Common 1.3 Bildirimler (Kaan, B6). Rows are created by triggers (db/02_triggers.sql). */
public final class NotificationService {

    private final Database db;

    public NotificationService(Database db) {
        this.db = db;
    }

    public TableData list(int userId, boolean onlyUnread) {
        return db.table("""
                SELECT b.bildirimid AS "No", b.ilanid AS "İlan No", b.olusturmazamani AS "Zaman",
                       b.bildirimtipi AS "Tip", b.mesaj AS "Bildirim", b.okundumu AS "Okundu"
                FROM bildirim b
                WHERE b.kullaniciid = ? AND (NOT ? OR NOT b.okundumu)
                ORDER BY b.olusturmazamani DESC, b.bildirimid DESC
                LIMIT 500
                """, userId, onlyUnread);
    }

    public void markRead(int userId, int bildirimId) {
        db.update("UPDATE bildirim SET okundumu = true WHERE bildirimid = ? AND kullaniciid = ?", bildirimId, userId);
    }

    public int markAllRead(int userId) {
        return db.update("UPDATE bildirim SET okundumu = true WHERE kullaniciid = ? AND NOT okundumu", userId);
    }

    public long unreadCount(int userId) {
        return ((Number) db.table("SELECT count(*) FROM bildirim WHERE kullaniciid = ? AND NOT okundumu", userId)
                .scalar()).longValue();
    }
}
