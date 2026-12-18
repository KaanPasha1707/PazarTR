package tr.pazartr.service;

import static tr.pazartr.db.Database.queryInt;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Locale;

import tr.pazartr.db.Database;
import tr.pazartr.service.Models.CurrentUser;
import tr.pazartr.service.Models.Registration;
import tr.pazartr.service.Models.Rol;

/** Menu 1.1 Giriş ve Kayıt (Nuh, A4). */
public final class AuthService {

    private final Database db;

    public AuthService(Database db) {
        this.db = db;
    }

    /**
     * Registration (Transaction): ADRES -> KULLANICI -> KULLANICI_CUZDAN (-> MAGAZA).
     * If any insert fails (duplicate e-mail, bad tax number...) nothing is kept.
     */
    public CurrentUser register(Registration r) {
        validate(r);
        String email = r.email().strip().toLowerCase(Locale.ROOT);   // ROOT: on a Turkish-locale JVM "I" would become "ı"
        String hash = PasswordHasher.hash(r.password());
        return db.tx(c -> {
            int adresId = queryInt(c,
                    "INSERT INTO adres (il, ilce, mahalle, acikadres) VALUES (?,?,?,?) RETURNING adresid",
                    r.address().il(), r.address().ilce(), r.address().mahalle(), r.address().acikAdres().strip());
            int userId = queryInt(c,
                    "INSERT INTO kullanici (adresid, ad, soyad, email, telefon, sifrehash, rol) "
                            + "VALUES (?,?,?,?,?,?,?) RETURNING kullaniciid",
                    adresId, r.ad().strip(), r.soyad().strip(), email, r.telefon().strip(), hash, r.rol().name());
            Database.execute(c, "INSERT INTO kullanici_cuzdan (kullaniciid) VALUES (?)", userId);
            if (r.rol() == Rol.Magaza) {
                var s = r.store();
                Database.execute(c,
                        "INSERT INTO magaza (kullaniciid, ticariunvan, vergino, vergidairesi, pakettipi) "
                                + "VALUES (?,?,?,?,?)",
                        userId, s.ticariUnvan().strip(), s.vergiNo().strip(), s.vergiDairesi().strip(), s.paketTipi());
            }
            return new CurrentUser(userId, r.ad().strip(), r.soyad().strip(), email, r.rol());
        });
    }

    /** E-mail + password check; the caller opens the panel that matches {@link CurrentUser#rol()}. */
    public CurrentUser login(String email, String password) {
        return db.read(c -> {
            try (PreparedStatement ps = Database.prepare(c,
                    "SELECT kullaniciid, ad, soyad, email, sifrehash, rol FROM kullanici WHERE email = ?",
                    email == null ? "" : email.strip().toLowerCase(Locale.ROOT));
                 ResultSet rs = ps.executeQuery()) {
                if (!rs.next() || !PasswordHasher.verify(password, rs.getString("sifrehash"))) {
                    throw new BusinessException("E-posta veya parola hatalı.");
                }
                return new CurrentUser(rs.getInt("kullaniciid"), rs.getString("ad"), rs.getString("soyad"),
                        rs.getString("email"), Rol.valueOf(rs.getString("rol")));
            }
        });
    }

    private static void validate(Registration r) {
        if (Models.blank(r.ad()) || Models.blank(r.soyad())) throw new BusinessException("Ad ve soyad zorunludur.");
        if (Models.blank(r.email()) || !r.email().contains("@")) throw new BusinessException("Geçerli bir e-posta girin.");
        if (r.telefon() == null || !r.telefon().strip().matches("0?5\\d{9}"))
            throw new BusinessException("Telefon 05XXXXXXXXX biçiminde olmalı.");
        if (r.password() == null || r.password().length() < 6)
            throw new BusinessException("Parola en az 6 karakter olmalı.");
        if (r.rol() == Rol.Admin) throw new BusinessException("Admin hesabı kayıt ekranından açılamaz.");
        r.address().validate();
        if (r.rol() == Rol.Magaza) {
            var s = r.store();
            if (s == null || Models.blank(s.ticariUnvan()) || Models.blank(s.vergiNo()) || Models.blank(s.vergiDairesi()))
                throw new BusinessException("Mağaza için ticari unvan, vergi no ve vergi dairesi zorunludur.");
        }
    }
}
