package tr.pazartr.db;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.net.ServerSocket;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

/**
 * The built-in PostgreSQL 16 server: real PostgreSQL binaries packed inside PazarTR.jar.
 *
 * <p>Why: the instructor (or anybody) should be able to run the project with Java only, without
 * installing Docker or PostgreSQL. On first start the binaries are unpacked into a work folder,
 * {@code initdb} creates a database cluster, and the server listens on {@code localhost:54329}
 * (not 5432, so it never clashes with a PostgreSQL the user may already have). Data stays in the
 * work folder between runs; closing the PazarTR control window stops the server.
 *
 * <p>Work folder: {@code %LOCALAPPDATA%\PazarTR} on Windows, {@code ~/.local/share/pazartr} on Linux.
 * PostgreSQL on Windows dislikes spaces and non-ASCII letters in paths (e.g. a user name "Çağrı"),
 * so on Windows we fall back to {@code C:\Users\Public\Documents\PazarTR} or {@code C:\PazarTR}.
 * The environment variable {@code PAZARTR_HOME} overrides the choice.
 */
public final class LocalServer implements AutoCloseable {

    public static final int PREFERRED_PORT = 54329;
    public static final String DB_NAME = "pazartr";
    public static final String DB_USER = "pazartr";
    public static final String DB_PASSWORD = "pazartr";

    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");

    private final EmbeddedPostgres pg;      // null when we attached to a server another PazarTR window started
    private final int port;
    private final Path home;

    private LocalServer(EmbeddedPostgres pg, int port, Path home) {
        this.pg = pg;
        this.port = port;
        this.home = home;
    }

    public int port() {
        return port;
    }

    public Path home() {
        return home;
    }

    /** True if this process started the server (and will stop it on close). */
    public boolean owned() {
        return pg != null;
    }

    /** The application database (user pazartr). */
    public Database database() {
        return new Database(Database.jdbcUrl("localhost", port, DB_NAME), DB_USER, DB_PASSWORD);
    }

    // ------------------------------------------------------------------ work folder

    /** Folder that holds the unpacked server, the data and the log. Created if missing. */
    public static Path workFolder() throws IOException {
        String override = System.getenv("PAZARTR_HOME");
        List<Path> candidates = new ArrayList<>();
        if (override != null && !override.isBlank()) candidates.add(Path.of(override));
        if (WINDOWS) {
            String local = System.getenv("LOCALAPPDATA");
            if (local != null) candidates.add(Path.of(local, "PazarTR"));
            String pub = System.getenv("PUBLIC");
            candidates.add(Path.of(pub != null ? pub : "C:\\Users\\Public", "Documents", "PazarTR"));
            candidates.add(Path.of("C:\\PazarTR"));
        } else {
            String xdg = System.getenv("XDG_DATA_HOME");
            candidates.add(xdg != null && !xdg.isBlank() ? Path.of(xdg, "pazartr")
                    : Path.of(System.getProperty("user.home"), ".local", "share", "pazartr"));
        }
        candidates.add(Path.of(System.getProperty("java.io.tmpdir"), "pazartr-" + safeUser()));
        for (Path c : candidates) {
            Path abs = c.toAbsolutePath();
            if (WINDOWS && !isPlainAscii(abs.toString())) continue;
            try {
                Files.createDirectories(abs);
                Path probe = Files.createTempFile(abs, "probe", ".tmp");
                Files.delete(probe);
                return abs;
            } catch (IOException | SecurityException ignored) {
                // try the next one
            }
        }
        throw new IOException("Veritabanı için yazılabilir bir klasör bulunamadı. PAZARTR_HOME ortam değişkeni ile "
                + "bir klasör belirtin (ör. C:\\PazarTR).");
    }

    private static boolean isPlainAscii(String s) {
        for (char ch : s.toCharArray()) if (ch <= ' ' || ch > '~') return false;
        return true;
    }

    private static String safeUser() {
        return System.getProperty("user.name", "user").replaceAll("[^A-Za-z0-9]", "");
    }

    // ------------------------------------------------------------------ start / stop

    /**
     * Starts the built-in server, or attaches to it when another PazarTR window already runs it.
     * Creates role + database {@code pazartr} on the very first start.
     */
    public static LocalServer start(Consumer<String> progress) throws IOException, SQLException {
        Path home = workFolder();
        Path data = home.resolve("pgdata");
        Path bin = home.resolve("pgbin");
        Files.createDirectories(bin);

        if (Files.exists(data.resolve("postmaster.pid"))) {
            Integer running = runningPort(data);
            if (running != null && heldByAnotherProcess(data) && canConnect(running)) {
                progress.accept("Açık olan PazarTR veritabanına bağlanılıyor…");
                return new LocalServer(null, running, home);
            }
            if (running != null && canConnect(running)) {
                // left over from a PazarTR that was killed: stop it cleanly, then start it as ours
                progress.accept("Önceki oturumdan kalan veritabanı sunucusu kapatılıyor…");
                stopOrphan(bin, data);
            }
        }

        boolean fresh = !Files.exists(data.resolve("postgresql.conf"));
        progress.accept(fresh ? "PostgreSQL 16 ilk kez hazırlanıyor (yaklaşık 10-30 sn)…"
                : "PostgreSQL 16 başlatılıyor…");
        int port = portFree(PREFERRED_PORT) ? PREFERRED_PORT : 0;
        File log = home.resolve("postgres.log").toFile();

        EmbeddedPostgres pg = null;
        IOException last = null;
        List<Map<String, String>> attempts = new ArrayList<>();
        for (Map<String, String> locale : fresh ? localeChoices() : List.of(Map.<String, String>of())) {
            attempts.add(locale);
            attempts.add(locale);          // second try of the same locale after supplying runtime DLLs
        }
        for (int i = 0; i < attempts.size(); i++) {
            Map<String, String> locale = attempts.get(i);
            boolean copied = supplyWindowsRuntime(bin);
            if (i % 2 == 1 && !copied && last != null) continue;    // nothing new to retry with
            try {
                EmbeddedPostgres.Builder b = EmbeddedPostgres.builder()
                        .setOverrideWorkingDirectory(bin.toFile())
                        .setDataDirectory(data)
                        .setCleanDataDirectory(false)
                        .setServerConfig("timezone", "Europe/Istanbul")
                        .setServerConfig("log_timezone", "Europe/Istanbul")
                        .setServerConfig("listen_addresses", "localhost")
                        .setServerConfig("max_connections", "100")
                        .setPGStartupWait(java.time.Duration.ofSeconds(60))
                        .setOutputRedirector(ProcessBuilder.Redirect.appendTo(log))
                        .setErrorRedirector(ProcessBuilder.Redirect.appendTo(log));
                if (port > 0) b.setPort(port);
                locale.forEach(b::setLocaleConfig);
                pg = b.start();
                break;
            } catch (IOException | RuntimeException e) {
                last = e instanceof IOException io ? io : new IOException(e.getMessage(), e);
                if (fresh) deleteTree(data);         // a half-initialised cluster: try again
                else if (i % 2 == 1) break;
            }
        }
        if (pg == null) {
            throw new IOException("PostgreSQL başlatılamadı. Ayrıntılar: " + log, last);
        }
        LocalServer s = new LocalServer(pg, pg.getPort(), home);
        Runtime.getRuntime().addShutdownHook(new Thread(s::close, "pazartr-db-stop"));
        s.ensureRoleAndDatabase();
        return s;
    }

    /** initdb locale choices, best first (UTF-8 + proper case-insensitive search for Turkish text). */
    private static List<Map<String, String>> localeChoices() {
        List<Map<String, String>> l = new ArrayList<>();
        if (WINDOWS) {
            l.add(Map.of("locale", "en-US"));
            l.add(Map.of("locale", "English_United States.1252"));
        } else {
            l.add(Map.of("locale", "C.UTF-8"));
            l.add(Map.of("locale", "en_US.UTF-8"));
        }
        l.add(Map.of());                              // the system default
        l.add(Map.of("locale", "C"));
        return l;
    }

    private void ensureRoleAndDatabase() throws SQLException {
        String url = Database.jdbcUrl("localhost", port, "postgres");
        try (Connection c = DriverManager.getConnection(url, "postgres", "postgres"); Statement st = c.createStatement()) {
            try (ResultSet rs = st.executeQuery("SELECT 1 FROM pg_roles WHERE rolname = '" + DB_USER + "'")) {
                if (!rs.next()) {
                    st.execute("CREATE ROLE " + DB_USER + " LOGIN SUPERUSER PASSWORD '" + DB_PASSWORD + "'");
                }
            }
            try (ResultSet rs = st.executeQuery("SELECT 1 FROM pg_database WHERE datname = '" + DB_NAME + "'")) {
                if (!rs.next()) {
                    st.execute("CREATE DATABASE " + DB_NAME + " OWNER " + DB_USER + " ENCODING 'UTF8' TEMPLATE template0");
                }
            }
        }
    }

    @Override
    public synchronized void close() {
        if (pg == null) return;
        try {
            pg.close();
        } catch (IOException | RuntimeException ignored) {
            // already stopped
        }
    }

    // ------------------------------------------------------------------ helpers

    private static final String[] VC_RUNTIME = {"vcruntime140.dll", "vcruntime140_1.dll", "msvcp140.dll"};

    /**
     * The Windows PostgreSQL binaries need the Microsoft Visual C++ runtime (VCRUNTIME140.dll,
     * MSVCP140.dll). Most PCs have it in System32; a very clean Windows may not. Every Java 21 for
     * Windows ships the same DLLs in its own bin folder, so we copy them next to postgres.exe
     * (Windows looks for DLLs in the program's folder first). Returns true if anything was copied.
     * Does nothing on Linux, when System32 already has them, or before the binaries are unpacked.
     */
    public static boolean supplyWindowsRuntime(Path binRoot) {
        if (!WINDOWS || !Files.isDirectory(binRoot)) return false;
        String sysRoot = System.getenv().getOrDefault("SystemRoot", "C:\\Windows");
        boolean systemHasIt = true;
        for (String dll : VC_RUNTIME) systemHasIt &= Files.isRegularFile(Path.of(sysRoot, "System32", dll));
        if (systemHasIt && !Boolean.getBoolean("pazartr.vcruntimeKopyala")) return false;   // test switch
        Path javaBin = Path.of(System.getProperty("java.home"), "bin");
        boolean copied = false;
        try (Stream<Path> s = Files.walk(binRoot, 4)) {
            for (Path exe : s.filter(p -> p.getFileName().toString().equalsIgnoreCase("postgres.exe")).toList()) {
                for (String dll : VC_RUNTIME) {
                    Path from = javaBin.resolve(dll);
                    Path to = exe.getParent().resolve(dll);
                    if (Files.isRegularFile(from) && !Files.exists(to)) {
                        Files.copy(from, to);
                        copied = true;
                    }
                }
            }
        } catch (IOException ignored) {
            // the start attempt reports the real problem
        }
        return copied;
    }

    /** postmaster.pid line 4 is the port. */
    private static Integer runningPort(Path data) {
        try {
            List<String> lines = Files.readAllLines(data.resolve("postmaster.pid"), StandardCharsets.UTF_8);
            return lines.size() >= 4 ? Integer.valueOf(lines.get(3).strip()) : null;
        } catch (IOException | NumberFormatException e) {
            return null;
        }
    }

    /** The embedded library keeps a file lock on pgdata/epg-lock while its JVM is alive. */
    private static boolean heldByAnotherProcess(Path data) {
        Path lock = data.resolve("epg-lock");
        if (!Files.exists(lock)) return false;
        try (RandomAccessFile f = new RandomAccessFile(lock.toFile(), "rw")) {
            FileLock l = f.getChannel().tryLock();
            if (l == null) return true;
            l.release();
            return false;
        } catch (OverlappingFileLockException e) {
            return true;
        } catch (IOException e) {
            return true;       // Windows: locked by another process
        }
    }

    private static boolean canConnect(int port) {
        try (Connection c = DriverManager.getConnection(Database.jdbcUrl("localhost", port, DB_NAME), DB_USER, DB_PASSWORD)) {
            return c.isValid(3);
        } catch (SQLException e) {
            return false;
        }
    }

    private static void stopOrphan(Path bin, Path data) {
        try (Stream<Path> s = Files.walk(bin)) {
            Path pgCtl = s.filter(p -> p.getFileName().toString().equals(WINDOWS ? "pg_ctl.exe" : "pg_ctl"))
                    .findFirst().orElse(null);
            if (pgCtl == null) return;
            Process p = new ProcessBuilder(pgCtl.toString(), "stop", "-D", data.toString(), "-m", "fast", "-w")
                    .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            p.waitFor(30, java.util.concurrent.TimeUnit.SECONDS);
        } catch (IOException | InterruptedException ignored) {
            // the start below reports any real problem
        }
    }

    private static boolean portFree(int port) {
        try (ServerSocket s = new ServerSocket(port, 1, java.net.InetAddress.getLoopbackAddress())) {
            s.setReuseAddress(true);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    static void deleteTree(Path dir) {
        if (!Files.exists(dir)) return;
        try (Stream<Path> s = Files.walk(dir)) {
            s.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException ignored) {
            // best effort
        }
    }

    /** For the status line in the control window. */
    public Map<String, String> describe() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("Sunucu", "PostgreSQL 16 (PazarTR içinde gömülü)");
        m.put("Adres", "localhost:" + port + "  ·  veritabanı / kullanıcı / parola: pazartr");
        m.put("Veri klasörü", home.toString());
        return m;
    }
}
