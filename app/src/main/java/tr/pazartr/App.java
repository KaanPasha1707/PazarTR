package tr.pazartr;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import tr.pazartr.db.DataSetup;
import tr.pazartr.db.Database;
import tr.pazartr.db.LocalServer;
import tr.pazartr.service.AddressCatalog;
import tr.pazartr.ui.ControlPanel;
import tr.pazartr.ui.StartupWindow;

/**
 * PazarTR desktop application entry point.
 *
 * <pre>
 *   java -jar PazarTR.jar             built-in PostgreSQL (default; needs only Java 21)
 *   java -jar PazarTR.jar --harici    use PGHOST/PGPORT/... or .env (Docker or your own PostgreSQL)
 *   java -jar PazarTR.jar --hazirla   no window: start the database, load data if needed, print counts, exit
 *   ... --hazirla --sifirla           same, but always reload fresh data
 * </pre>
 *
 * On start: the database is started (first time: unpacked + initialised), and if it is empty the
 * schema (db/*.sql) and the demo data are loaded. Then the control panel opens.
 */
public final class App {

    private App() {
    }

    public static void main(String[] args) {
        List<String> a = List.of(args);
        boolean external = a.contains("--harici") || a.contains("--external")
                || "harici".equalsIgnoreCase(System.getenv("PAZARTR_DB"));
        if (a.contains("--hazirla") || a.contains("--prepare")) {
            System.exit(prepareHeadless(external, a.contains("--sifirla")));
            return;
        }

        try {
            for (UIManager.LookAndFeelInfo i : UIManager.getInstalledLookAndFeels()) {
                if ("Nimbus".equals(i.getName())) UIManager.setLookAndFeel(i.getClassName());
            }
        } catch (Exception ignored) {
            // default look and feel
        }
        StartupWindow splash = new StartupWindow("başlatılıyor…",
                "İlk açılışta gömülü PostgreSQL kurulur ve örnek veri (300.000 satır) yüklenir: 1-2 dakika sürebilir. "
                        + "Sonraki açılışlar birkaç saniyedir.");
        SwingUtilities.invokeLater(() -> splash.setVisible(true));

        Thread boot = new Thread(() -> {
            try {
                LocalServer server = null;
                Database db;
                if (external) {
                    db = Database.fromEnvironment();
                    splash.status("Harici veritabanına bağlanılıyor: " + db.url());
                    db.connect().close();
                } else {
                    server = LocalServer.start(splash::status);
                    db = server.database();
                }
                if (!DataSetup.isReady(db)) {
                    DataSetup.rebuild(db, splash::status);
                }
                splash.status("Adres listesi okunuyor…");
                AddressCatalog addresses = AddressCatalog.load();
                LocalServer s = server;
                SwingUtilities.invokeLater(() -> {
                    splash.dispose();
                    new ControlPanel(db, s, addresses).setVisible(true);
                });
            } catch (Throwable e) {
                e.printStackTrace();
                SwingUtilities.invokeLater(() -> {
                    splash.dispose();
                    JOptionPane.showMessageDialog(null, startupHelp(e, external), "PazarTR başlatılamadı",
                            JOptionPane.ERROR_MESSAGE);
                    System.exit(1);
                });
            }
        }, "pazartr-boot");
        boot.start();
    }

    private static String startupHelp(Throwable e, boolean external) {
        StringBuilder b = new StringBuilder("PazarTR başlatılamadı.\n\n");
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        b.append(e.getMessage() != null ? e.getMessage() : e.toString()).append('\n');
        if (root != e && root.getMessage() != null) b.append("Neden: ").append(root.getMessage()).append('\n');
        b.append('\n');
        if (external) {
            b.append("Harici modda PGHOST / PGPORT / PGDATABASE / PGUSER / PGPASSWORD ayarlarını kontrol edin.\n");
        } else {
            try {
                b.append("Günlük dosyası: ").append(LocalServer.workFolder().resolve("postgres.log")).append('\n');
            } catch (Exception ignored) {
                // no folder
            }
            b.append("Öneriler: bilgisayarı yeniden başlatıp tekrar deneyin; olmazsa KILAVUZ.html → Sorun giderme.");
        }
        return b.toString();
    }

    /** Command-line preparation (no window). Exit code 0 = ready. */
    private static int prepareHeadless(boolean external, boolean reset) {
        try {
            LocalServer server = null;
            Database db;
            if (external) {
                db = Database.fromEnvironment();
            } else {
                server = LocalServer.start(s -> System.out.println("  " + s));
                db = server.database();
                System.out.println("Veri klasörü: " + server.home() + "  ·  port " + server.port());
            }
            long t0 = System.currentTimeMillis();
            if (reset || !DataSetup.isReady(db)) {
                DataSetup.rebuild(db, s -> System.out.println("  " + s));
                System.out.printf("Veri yüklendi: %.1f sn%n", (System.currentTimeMillis() - t0) / 1000.0);
            }
            System.out.println("HAZIR: " + DataSetup.summary(db));
            if (server != null) server.close();
            return 0;
        } catch (Throwable e) {
            e.printStackTrace();
            return 1;
        }
    }

    /** Folder of PazarTR.jar (or the working directory when run from an IDE). */
    public static Path packageDir() {
        try {
            Path code = Path.of(App.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (Files.isRegularFile(code)) return code.getParent();
        } catch (Exception ignored) {
            // fall through
        }
        return Path.of("").toAbsolutePath();
    }
}
