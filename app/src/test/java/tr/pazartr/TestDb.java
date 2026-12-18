package tr.pazartr;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import tr.pazartr.db.DataSetup;
import tr.pazartr.db.Database;
import tr.pazartr.db.LocalServer;
import tr.pazartr.service.AuthService;
import tr.pazartr.service.ListingService;
import tr.pazartr.service.Models.Address;
import tr.pazartr.service.Models.CurrentUser;
import tr.pazartr.service.Models.EmlakDetails;
import tr.pazartr.service.Models.IkinciElDetails;
import tr.pazartr.service.Models.IlanTipi;
import tr.pazartr.service.Models.NewListing;
import tr.pazartr.service.Models.Photo;
import tr.pazartr.service.Models.Registration;
import tr.pazartr.service.Models.Rol;
import tr.pazartr.service.Models.VasitaDetails;

/**
 * One embedded PostgreSQL 16 per test JVM, built from the real db/*.sql files
 * (the same files Docker runs), so tests check the actual schema and triggers.
 */
public final class TestDb {

    private static Database db;
    private static final AtomicInteger SEQ = new AtomicInteger();

    private TestDb() {
    }

    public static synchronized Database get() {
        if (db == null) db = fresh();
        return db;
    }

    /** The shared test database seen through the customer login (rol_musteri, db/06_roles.sql). */
    public static Database asCustomer() {
        return get().as("pazartr_musteri", "pazartr");
    }

    /** The shared test database seen through the admin login (rol_yonetici). */
    public static Database asAdmin() {
        return get().as("pazartr_yonetici", "pazartr");
    }

    /**
     * A separate, empty PostgreSQL with the project schema (for tests that need exclusive data).
     * The schema comes from db/*.sql as packed into the jar (the same files the app and Docker use).
     * Binaries and data live under the PazarTR work folder, because PostgreSQL on Windows fails in
     * folders with spaces or non-ASCII letters (e.g. a Turkish user name in the temp path).
     */
    public static synchronized Database fresh() {
        try {
            Path base = LocalServer.workFolder().resolve("test-pg");
            if (SERVERS.isEmpty()) removeStaleDataDirs(base);
            LocalServer.supplyWindowsRuntime(base.resolve("bin"));
            EmbeddedPostgres pg;
            try {
                pg = startServer(base);
            } catch (IOException | RuntimeException e) {
                // a clean Windows without the VC++ runtime: copy it from Java and try once more
                if (!LocalServer.supplyWindowsRuntime(base.resolve("bin"))) throw e;
                pg = startServer(base);
            }
            SERVERS.add(pg);
            Database d = new Database(Database.jdbcUrl("localhost", pg.getPort(), "postgres"), "postgres", "postgres");
            try (Connection c = d.connect()) {
                DataSetup.installSchema(c, s -> { });
            }
            return d;
        } catch (Exception e) {
            throw new IllegalStateException("Could not start embedded PostgreSQL", e);
        }
    }

    private static EmbeddedPostgres startServer(Path base) throws IOException {
        return EmbeddedPostgres.builder()
                .setOverrideWorkingDirectory(base.resolve("bin").toFile())
                .setDataDirectory(base.resolve("data-" + UUID.randomUUID()))
                .setCleanDataDirectory(true)
                .setServerConfig("timezone", "Europe/Istanbul")
                .start();
    }

    private static final List<EmbeddedPostgres> SERVERS = new java.util.concurrent.CopyOnWriteArrayList<>();

    static {
        // fallback for runners without the session listener; normally StopTestDatabases runs first
        Runtime.getRuntime().addShutdownHook(new Thread(TestDb::stopAll));
    }

    /** Stops every test server and deletes its data folder. Called when the test run ends. */
    public static void stopAll() {
        for (EmbeddedPostgres pg : SERVERS) {
            try {
                pg.close();
            } catch (IOException | RuntimeException | LinkageError ignored) {
                // already stopped
            }
        }
        SERVERS.clear();
    }

    /** Data folders of earlier runs that were killed before they could clean up. */
    private static void removeStaleDataDirs(Path base) {
        try (var dirs = java.nio.file.Files.list(base)) {
            for (Path d : dirs.filter(p -> p.getFileName().toString().startsWith("data-")).toList()) {
                if (java.nio.file.Files.exists(d.resolve("postmaster.pid"))) continue;     // still running
                try (var walk = java.nio.file.Files.walk(d)) {
                    walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
                }
            }
        } catch (IOException ignored) {
            // first run: nothing to clean
        }
    }

    /** A fresh database with the schema AND the bundled demo data (same loader as the app). */
    public static Database seeded() {
        Database d = fresh();
        try (Connection c = d.connect()) {
            DataSetup.loadSeed(c, s -> { });
        } catch (Exception e) {
            throw new IllegalStateException("Could not load the bundled seed data", e);
        }
        return d;
    }

    // ---------- fixtures ----------

    public static Address addr(String il) {
        return new Address(il, "Merkez", "Cumhuriyet Mah.", "Test Sk. No:" + SEQ.incrementAndGet());
    }

    public static CurrentUser user(String prefix) {
        int n = SEQ.incrementAndGet();
        return new AuthService(get()).register(new Registration("Test", prefix + n, prefix + n + "@test.com",
                String.format("05%09d", n), "secret123", addr("Ankara"), Rol.Bireysel, null));
    }

    public static int ikinciEl(int sellerId, String price) {
        return new ListingService(get()).create(sellerId, new NewListing(IlanTipi.IkinciEl, 31,
                "Test telefon " + SEQ.incrementAndGet(), "Temiz kullanılmış", new BigDecimal(price), null,
                new IkinciElDetails("IkinciEl", false, new BigDecimal("2"), true),
                List.of(new Photo("a.jpg", false), new Photo("b.jpg", true))));
    }

    public static int vasita(int sellerId, String price) {
        return new ListingService(get()).create(sellerId, new NewListing(IlanTipi.Vasita, 11,
                "Test araba " + SEQ.incrementAndGet(), "Hatasız", new BigDecimal(price), addr("İzmir"),
                new VasitaDetails("Renault", "Clio", 2018, 90000, "Benzin", "Manuel", "Hatchback", 1200, BigDecimal.ZERO),
                List.of()));
    }

    public static int emlak(int sellerId, String price) {
        return new ListingService(get()).create(sellerId, new NewListing(IlanTipi.Emlak, 21,
                "Test daire " + SEQ.incrementAndGet(), "Metroya yakın", new BigDecimal(price), addr("İstanbul"),
                new EmlakDetails("Satilik", 110, "3+1", 5, "2", "Kombi", new BigDecimal("750")), List.of()));
    }

    public static Object scalar(String sql, Object... params) {
        return get().table(sql, params).scalar();
    }

    public static BigDecimal balance(int userId) {
        return (BigDecimal) scalar("SELECT bakiye FROM kullanici_cuzdan WHERE kullaniciid = ?", userId);
    }

    public static long count(String sql, Object... params) {
        return ((Number) scalar(sql, params)).longValue();
    }
}
