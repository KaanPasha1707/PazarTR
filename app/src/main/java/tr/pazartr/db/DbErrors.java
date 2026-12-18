package tr.pazartr.db;

import java.sql.SQLException;
import java.util.Map;

import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;

/** Turns PostgreSQL errors into short Turkish messages the UI can show. */
public final class DbErrors {

    private DbErrors() {
    }

    /** Unchecked wrapper so services and UI do not need throws clauses everywhere. */
    public static final class DataException extends RuntimeException {
        private final String sqlState;

        public DataException(String message, String sqlState, Throwable cause) {
            super(message, cause);
            this.sqlState = sqlState;
        }

        public String sqlState() {
            return sqlState;
        }
    }

    private static final Map<String, String> CONSTRAINTS = Map.ofEntries(
            Map.entry("kullanici_email_key", "Bu e-posta adresi zaten kayıtlı."),
            Map.entry("kullanici_telefon_key", "Bu telefon numarası zaten kayıtlı."),
            Map.entry("magaza_vergino_key", "Bu vergi numarası ile kayıtlı bir mağaza var."),
            Map.entry("kargo_takip_takipkodu_key", "Bu kargo takip kodu zaten kullanılmış."),
            Map.entry("kargo_takip_siparisid_key", "Bu siparişin kargo kaydı zaten var."),
            Map.entry("uq_siparis_aktif_ilan", "Bu ilan için zaten aktif bir sipariş var."),
            Map.entry("uq_ilan_fotograf_vitrin", "Bir ilanda yalnızca bir vitrin fotoğrafı olabilir."),
            Map.entry("favori_listesi_pkey", "Bu ilan zaten favorilerinizde."),
            Map.entry("chk_cuzdan_bakiye", "Cüzdan bakiyesi yetersiz."),
            Map.entry("chk_ilan_fiyat", "Fiyat sıfırdan büyük olmalı."),
            Map.entry("chk_fiyat_gecmisi", "Yeni fiyat eskisinden farklı ve sıfırdan büyük olmalı."),
            Map.entry("chk_mesaj_kendine", "Kendinize mesaj gönderemezsiniz."),
            Map.entry("chk_kategori_kendisi", "Bir kategori kendi üst kategorisi olamaz."),
            Map.entry("chk_magaza_vergino", "Vergi numarası 10 veya 11 haneli olmalı."),
            Map.entry("chk_kullanici_email", "Geçerli bir e-posta adresi girin."));

    public static DataException wrap(SQLException e) {
        String state = e.getSQLState();
        String constraint = null;
        String serverMsg = e.getMessage();
        if (e instanceof PSQLException pe && pe.getServerErrorMessage() != null) {
            ServerErrorMessage m = pe.getServerErrorMessage();
            constraint = m.getConstraint();
            serverMsg = m.getMessage();
        }
        if (constraint != null && CONSTRAINTS.containsKey(constraint)) {
            return new DataException(CONSTRAINTS.get(constraint), state, e);
        }
        String msg = switch (state == null ? "" : state) {
            case "23503" -> "Bu kayda bağlı başka kayıtlar olduğu için işlem yapılamaz (silme kısıtı).";
            case "23505" -> "Bu değer zaten kayıtlı (" + constraint + ").";
            case "23514", "23001" -> serverMsg;      // our triggers raise readable Turkish messages
            case "23502" -> "Zorunlu bir alan boş bırakıldı.";
            case "40001", "40P01" -> "İşlem eşzamanlı başka bir işlemle çakıştı, lütfen tekrar deneyin.";
            case "08001", "08006", "08004" -> "Veritabanına bağlanılamadı. PazarTR Kontrol Paneli penceresi açık mı?";
            default -> "Veritabanı hatası: " + serverMsg;
        };
        return new DataException(msg, state, e);
    }
}
