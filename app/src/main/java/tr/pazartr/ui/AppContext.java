package tr.pazartr.ui;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import tr.pazartr.db.Database;
import tr.pazartr.service.AccountService;
import tr.pazartr.service.AddressCatalog;
import tr.pazartr.service.AdminService;
import tr.pazartr.service.AnalyticsService;
import tr.pazartr.service.AuthService;
import tr.pazartr.service.CategoryService;
import tr.pazartr.service.FavoriteService;
import tr.pazartr.service.ListingDetailService;
import tr.pazartr.service.ListingService;
import tr.pazartr.service.MessageService;
import tr.pazartr.service.Models.CurrentUser;
import tr.pazartr.service.Models.Rol;
import tr.pazartr.service.NotificationService;
import tr.pazartr.service.OrderService;
import tr.pazartr.service.SearchService;
import tr.pazartr.service.StatsService;

/**
 * Everything a window needs: the logged-in user and the application-layer services.
 *
 * <p>Role-based database security (db/06_roles.sql): the services of a window connect with the
 * database user that matches the application role. The login / registration window and Bireysel /
 * Mağaza users use {@code pazartr_musteri} (rol_musteri); Admin users use {@code pazartr_yonetici}
 * (rol_yonetici). If those users do not exist (an old database), the owner connection is used.
 */
public final class AppContext {

    public static final String MUSTERI_DB_USER = "pazartr_musteri";
    public static final String YONETICI_DB_USER = "pazartr_yonetici";
    public static final String ROLE_DB_PASSWORD = "pazartr";

    /** Connection of the schema owner (control panel, SQL console, demo tools). */
    public final Database owner;
    /** Connection used by this window's services. */
    public final Database db;
    public final AddressCatalog addresses;
    public CurrentUser user;

    // Workflow A (Nuh)
    public final AuthService auth;
    public final AccountService account;
    public final OrderService orders;
    public final ListingService listings;
    public final CategoryService categories;
    public final AdminService admin;

    // Workflow B (Kaan)
    public final SearchService search;
    public final ListingDetailService detail;
    public final FavoriteService favorites;
    public final MessageService messages;
    public final NotificationService notifications;
    public final StatsService stats;
    public final AnalyticsService analytics;

    /** Context of the login / registration window (customer database role). */
    public AppContext(Database owner, AddressCatalog addresses) {
        this(owner, roleDb(owner, MUSTERI_DB_USER), addresses);
    }

    private AppContext(Database owner, Database db, AddressCatalog addresses) {
        this.owner = owner;
        this.db = db;
        this.addresses = addresses;
        auth = new AuthService(db);
        account = new AccountService(db);
        orders = new OrderService(db);
        listings = new ListingService(db);
        categories = new CategoryService(db);
        admin = new AdminService(db);
        search = new SearchService(db);
        detail = new ListingDetailService(db);
        favorites = new FavoriteService(db);
        messages = new MessageService(db);
        notifications = new NotificationService(db);
        stats = new StatsService(db);
        analytics = new AnalyticsService(db);
    }

    /** A new context for a logged-in user, connected with that role's database user. */
    public AppContext forUser(CurrentUser u) {
        String dbUser = u.rol() == Rol.Admin ? YONETICI_DB_USER : MUSTERI_DB_USER;
        AppContext c = new AppContext(owner, roleDb(owner, dbUser), addresses);
        c.user = u;
        return c;
    }

    /** A fresh login-window context (after "Çıkış"). */
    public AppContext loginContext() {
        return new AppContext(owner, addresses);
    }

    public int userId() {
        return user.id();
    }

    private static final Map<String, Database> ROLE_DBS = new ConcurrentHashMap<>();

    /** The role user's connection factory, or the owner's when that user cannot log in. */
    static Database roleDb(Database owner, String dbUser) {
        return ROLE_DBS.computeIfAbsent(owner.url() + "|" + dbUser, k -> {
            Database d = owner.as(dbUser, ROLE_DB_PASSWORD);
            try (Connection c = d.connect()) {
                return d;
            } catch (SQLException e) {
                System.err.println("Rol kullanıcısı " + dbUser + " ile bağlanılamadı, sahip bağlantısı kullanılıyor: "
                        + e.getMessage());
                return owner;
            }
        });
    }
}
