package tr.pazartr.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.GridLayout;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import tr.pazartr.App;
import tr.pazartr.db.DataSetup;
import tr.pazartr.db.Database;
import tr.pazartr.db.LocalServer;
import tr.pazartr.service.AddressCatalog;
import tr.pazartr.ui.common.LoginFrame;
import tr.pazartr.ui.console.SqlConsoleFrame;
import tr.pazartr.ui.tools.RaceDemoFrame;
import tr.pazartr.ui.tools.TestRunnerFrame;

/**
 * The first window: database status and one-click entry points for every part of the demo.
 * Every button opens a NEW window, so the seller and the buyer can be side by side.
 * Closing this window closes PazarTR and stops the built-in database.
 */
public final class ControlPanel extends JFrame {

    private final Database db;
    private final LocalServer server;     // null in external mode (Docker / own PostgreSQL)
    private final AddressCatalog addresses;
    private final JLabel status = new JLabel();

    public ControlPanel(Database db, LocalServer server, AddressCatalog addresses) {
        super("PazarTR · Kontrol Paneli");
        this.db = db;
        this.server = server;
        this.addresses = addresses;
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                quit();
            }
        });

        JLabel head = new JLabel("<html><span style='font-size:22px;color:#2E4A7D'><b>PazarTR</b></span><br>"
                + "<span style='font-size:11px'>İlan ve <b>Param Güvende</b> (escrow) alışveriş platformu · "
                + "BIL372 Veritabanı Sistemleri</span><br>"
                + "<span style='font-size:10px;color:#666'>Kaan Zor · Nuh Yusuf Sabırer</span></html>");
        head.setBorder(BorderFactory.createEmptyBorder(14, 16, 8, 16));

        status.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 1, 0, new Color(0xD0D7E2)),
                BorderFactory.createEmptyBorder(8, 16, 8, 16)));
        status.setOpaque(true);
        status.setBackground(new Color(0xF3F6FA));

        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));

        body.add(section("1", "Uygulamayı açın", "Her düğme yeni bir pencere açar ve o kullanıcıyla giriş yapar. "
                + "Satıcı ve alıcı pencereleri ekranın iki yarısına yerleşir.",
                grid(4,
                        big("Satıcı", "demo.satici", () -> openAs("demo.satici@pazartr.com", "Pazar123!", Side.LEFT)),
                        big("Alıcı", "demo.alici", () -> openAs("demo.alici@pazartr.com", "Pazar123!", Side.RIGHT)),
                        big("Mağaza", "demo.magaza", () -> openAs("demo.magaza@pazartr.com", "Pazar123!", Side.CENTER)),
                        big("Yönetici", "admin", () -> openAs("admin@pazartr.com", "Admin123!", Side.CENTER))),
                Ui.row(Ui.button("Giriş ekranı (başka kullanıcı / yeni kayıt)", this::openLogin))));

        body.add(section("2", "Veritabanını inceleyin", "SQL Konsolu: hazır demo sorguları (tablolar, trigger'lar, "
                + "transaction, kilit, kurallar, analitik, EXPLAIN) veya kendi SQL'iniz. Kilit gösterisi için iki konsol açın.",
                grid(2,
                        big("SQL Konsolu", "yeni oturum penceresi", this::openConsole),
                        big("Eşzamanlılık gösterisi", "4 alıcı aynı ilanı almaya çalışır", () -> new RaceDemoFrame(db).setVisible(true))),
                null));

        body.add(section("3", "Testler", "JUnit testleri ayrı, geçici veritabanlarında çalışır; demo verisine dokunmaz.",
                grid(2,
                        big("Otomatik testleri çalıştır", "JUnit · yaklaşık 1-2 dk", this::openTests),
                        big("Verileri sıfırla", "demoya baştan başlamak için", this::resetData)),
                null));

        JPanel links = Ui.row(Ui.button("Kılavuzu aç (KILAVUZ.html)", this::openGuide),
                Ui.button("Veri klasörünü aç", this::openDataFolder),
                Ui.button("Kapat", this::quit));
        JLabel foot = new JLabel("<html><span style='color:#666'>Bu pencereyi kapatınca tüm PazarTR pencereleri ve "
                + "veritabanı kapanır. Veriler silinmez.</span></html>");
        foot.setBorder(BorderFactory.createEmptyBorder(0, 16, 10, 16));
        JPanel south = new JPanel(new BorderLayout());
        south.add(links, BorderLayout.NORTH);
        south.add(foot, BorderLayout.SOUTH);
        links.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 10));

        JPanel top = new JPanel(new BorderLayout());
        top.add(head, BorderLayout.NORTH);
        top.add(status, BorderLayout.SOUTH);

        JPanel root = new JPanel(new BorderLayout());
        root.add(top, BorderLayout.NORTH);
        root.add(body, BorderLayout.CENTER);
        root.add(south, BorderLayout.SOUTH);
        setContentPane(root);
        refreshStatus();
        pack();
        setMinimumSize(new Dimension(640, getHeight()));
        setLocationRelativeTo(null);
    }

    // ------------------------------------------------------------------ layout helpers

    private static JComponent section(String no, String title, String text, JComponent main, JComponent extra) {
        JPanel p = new JPanel(new BorderLayout(0, 4));
        p.setBorder(BorderFactory.createEmptyBorder(8, 4, 8, 4));
        JLabel l = new JLabel("<html><body style='width:560px'><span style='font-size:13px'><b>" + no + " · " + title
                + "</b></span><br><span style='color:#555'>" + text + "</span></body></html>");
        p.add(l, BorderLayout.NORTH);
        p.add(main, BorderLayout.CENTER);
        if (extra != null) p.add(extra, BorderLayout.SOUTH);
        p.setAlignmentX(LEFT_ALIGNMENT);
        JPanel wrap = new JPanel(new BorderLayout());
        wrap.add(p);
        wrap.add(Box.createVerticalStrut(2), BorderLayout.SOUTH);
        return wrap;
    }

    private static JPanel grid(int cols, JComponent... items) {
        JPanel g = new JPanel(new GridLayout(0, cols, 8, 8));
        for (JComponent c : items) g.add(c);
        return g;
    }

    private static JButton big(String title, String sub, Runnable action) {
        JButton b = new JButton("<html><center><b style='font-size:12px'>" + title + "</b><br>"
                + "<span style='font-size:9px;color:#555'>" + sub + "</span></center></html>");
        b.setPreferredSize(new Dimension(140, 52));
        b.addActionListener(e -> action.run());
        return b;
    }

    // ------------------------------------------------------------------ actions

    private enum Side { LEFT, RIGHT, CENTER }

    private void openAs(String email, String password, Side side) {
        Ui.attempt(this, () -> {
            AppContext login = new AppContext(db, addresses);
            MainFrame f = new MainFrame(login.forUser(login.auth.login(email, password)));
            if (side == Side.LEFT) f.showTab("Satıcı Paneli");      // the seller starts in the seller panel
            place(f, side);
            f.setVisible(true);
        });
    }

    private static void place(Window f, Side side) {
        Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        if (side == Side.CENTER || screen.width < 1600) {
            f.setSize(Math.min(f.getWidth(), screen.width), Math.min(f.getHeight(), screen.height));
            f.setLocationRelativeTo(null);
            return;
        }
        int w = screen.width / 2;
        f.setBounds(side == Side.LEFT ? screen.x : screen.x + w, screen.y, w, screen.height);
    }

    private void openLogin() {
        LoginFrame f = new LoginFrame(new AppContext(db, addresses));
        f.setVisible(true);
    }

    private void openConsole() {
        Ui.attempt(this, () -> new SqlConsoleFrame(db).setVisible(true));
    }

    private void openTests() {
        if (TestRunnerFrame.locate() == null) {
            Ui.error(this, "Test dosyaları bulunamadı (lib/pazartr-tests.jar, lib/junit-console.jar).\n"
                    + "Kaynak koddan: cd app  →  mvn test");
            return;
        }
        new TestRunnerFrame().setVisible(true);
    }

    private void resetData() {
        if (!Ui.confirm(this, "Tüm veriler silinip örnek veri yeniden yüklenecek (yaklaşık 30-60 sn).\n"
                + "Açık uygulama ve SQL konsolu pencereleri kapanacak. Devam edilsin mi?")) {
            return;
        }
        closeOtherWindows();
        StartupWindow w = new StartupWindow("Veriler sıfırlanıyor", "Şema db/*.sql dosyalarından yeniden kuruluyor "
                + "ve 300.000 satırlık örnek veri COPY ile tek transaction'da yükleniyor.");
        w.setVisible(true);
        setEnabled(false);
        Thread t = new Thread(() -> {
            String error = null;
            try {
                DataSetup.rebuild(db, w::status);
            } catch (RuntimeException e) {
                error = e.getMessage();
            }
            String err = error;
            SwingUtilities.invokeLater(() -> {
                w.dispose();
                setEnabled(true);
                refreshStatus();
                toFront();
                if (err != null) Ui.error(this, "Sıfırlama başarısız: " + err);
                else Ui.info(this, "Veriler sıfırlandı. Demo baştan başlayabilir.");
            });
        }, "pazartr-reset");
        t.start();
    }

    private void closeOtherWindows() {
        SqlConsoleFrame.closeAll();
        for (Window w : Window.getWindows()) {
            if (w != this && w.isDisplayable()) w.dispose();
        }
    }

    private void openGuide() {
        Path guide = App.packageDir().resolve("KILAVUZ.html");
        if (!Files.isRegularFile(guide)) {
            Ui.info(this, "KILAVUZ.html bulunamadı. Paketin ana klasöründe olmalı.");
            return;
        }
        Ui.attempt(this, () -> Desktop.getDesktop().browse(guide.toUri()));
    }

    private void openDataFolder() {
        if (server == null) {
            Ui.info(this, "Harici veritabanı kullanılıyor: " + db.url());
            return;
        }
        Ui.attempt(this, () -> Desktop.getDesktop().open(server.home().toFile()));
    }

    private void refreshStatus() {
        String where = server != null
                ? "Gömülü PostgreSQL 16 · localhost:" + server.port() + " · veritabanı/kullanıcı/parola: pazartr"
                : "Harici PostgreSQL · " + db.url().replaceAll("\\?.*", "");
        String counts = DataSetup.summary(db);
        status.setText("<html><span style='color:#1E7B34'>●</span> <b>Veritabanı çalışıyor</b> — " + where
                + "<br><span style='color:#444'>" + counts + "</span></html>");
    }

    private void quit() {
        long others = java.util.Arrays.stream(Window.getWindows())
                .filter(w -> w != this && w.isShowing()).count();
        if (others > 0 && !Ui.confirm(this, "Açık " + others + " PazarTR penceresi ve veritabanı kapanacak. Çıkılsın mı?")) {
            return;
        }
        SqlConsoleFrame.closeAll();
        setVisible(false);
        dispose();
        System.exit(0);           // the shutdown hook stops the built-in PostgreSQL
    }
}
