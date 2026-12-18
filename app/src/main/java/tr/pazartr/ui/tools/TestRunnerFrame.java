package tr.pazartr.ui.tools;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;

import tr.pazartr.App;

/**
 * Runs the project's automated JUnit tests in a separate Java process and shows the output live.
 * The tests start their OWN temporary PostgreSQL servers, so the demo data is never touched.
 * Needs lib/junit-console.jar and lib/pazartr-tests.jar next to PazarTR.jar (the portable package
 * has them); the same thing runs from the command line with the Testleri-Calistir scripts.
 */
public final class TestRunnerFrame extends JFrame {

    private final JTextArea out = new JTextArea();
    private final JLabel banner = new JLabel(" ");
    private final JButton again = new JButton("Tekrar çalıştır");
    private Process process;

    /** {main jar, tests jar, junit console jar} or null if this is not a full package. */
    public static Path[] locate() {
        try {
            Path code = Path.of(App.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            List<Path[]> options = new ArrayList<>();
            if (Files.isRegularFile(code)) {
                Path dir = code.getParent();
                options.add(new Path[] {code, dir.resolve("lib/pazartr-tests.jar"), dir.resolve("lib/junit-console.jar")});
            } else {                                     // running from target/classes (IDE / mvn)
                Path target = code.getParent();
                options.add(new Path[] {target.resolve("pazartr.jar"), target.resolve("pazartr-tests.jar"),
                        target.resolve("test-lib/junit-console.jar")});
            }
            for (Path[] p : options) {
                if (Files.isRegularFile(p[0]) && Files.isRegularFile(p[1]) && Files.isRegularFile(p[2])) return p;
            }
        } catch (Exception ignored) {
            // not available
        }
        return null;
    }

    public static List<String> command(Path[] jars) {
        String javaExe = ProcessHandle.current().info().command().orElse("java");
        File javaw = new File(javaExe);
        if (javaw.getName().toLowerCase(java.util.Locale.ROOT).startsWith("javaw")) {
            File plain = new File(javaw.getParentFile(), javaw.getName().replace("javaw", "java"));
            if (plain.isFile()) javaExe = plain.getPath();
        }
        // Paths are passed RELATIVE to the working directory (see workDir): the Windows java launcher
        // reads arguments in the ANSI code page, so letters like "Ş" in a folder name would break.
        Path base = workDir(jars);
        return List.of(javaExe, "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8",
                "-jar", rel(base, jars[2]), "execute", "--disable-banner", "--disable-ansi-colors", "--details=tree",
                "--class-path", rel(base, jars[0]) + File.pathSeparator + rel(base, jars[1]),
                "--select-package", "tr.pazartr");
    }

    /** The folder of the main jar; the test process runs there. */
    public static Path workDir(Path[] jars) {
        return jars[0].toAbsolutePath().getParent();
    }

    private static String rel(Path base, Path p) {
        return base.relativize(p.toAbsolutePath()).toString();
    }

    public TestRunnerFrame() {
        super("PazarTR · Otomatik Testler (JUnit)");
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JLabel head = new JLabel("<html><body style='width:760px'><b style='font-size:13px'>Otomatik testler</b><br>"
                + "Testler kendi geçici PostgreSQL sunucularını açar, şemayı <code>db/*.sql</code> dosyalarından kurar ve "
                + "şunları kontrol eder: her transaction ya tamamen işler ya tamamen geri alınır; 4 alıcı aynı ilana "
                + "yarışınca tam 1 sipariş oluşur; her trigger ve kısıt çalışır; 300.000 satırlık veri tüm kurallara "
                + "uyar; 8 analitik sorgu ve indeks karşılaştırması çalışır; her rolün her ekranı açılır. "
                + "Demo verilerinize dokunulmaz. Süre: yaklaşık 1-2 dakika.</body></html>");
        head.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        out.setEditable(false);
        out.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        banner.setOpaque(true);
        banner.setFont(banner.getFont().deriveFont(Font.BOLD, 15f));
        banner.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        again.addActionListener(e -> start());
        JPanel south = new JPanel(new BorderLayout());
        south.add(banner, BorderLayout.CENTER);
        south.add(again, BorderLayout.EAST);
        JPanel root = new JPanel(new BorderLayout());
        root.add(head, BorderLayout.NORTH);
        root.add(new JScrollPane(out), BorderLayout.CENTER);
        root.add(south, BorderLayout.SOUTH);
        setContentPane(root);
        setPreferredSize(new Dimension(1000, 760));
        pack();
        setLocationRelativeTo(null);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                if (process != null) process.destroy();
            }
        });
        start();
    }

    private void start() {
        Path[] jars = locate();
        if (jars == null) {
            out.setText("Test dosyaları bulunamadı (lib/pazartr-tests.jar ve lib/junit-console.jar).\n"
                    + "Kaynak koddan çalıştırıyorsanız: cd app && mvn test");
            return;
        }
        again.setEnabled(false);
        out.setText("");
        setBanner(null, "⏳ Testler çalışıyor…");
        Thread t = new Thread(() -> {
            int failed = -1;
            int ok = -1;
            try {
                ProcessBuilder pb = new ProcessBuilder(command(jars)).redirectErrorStream(true)
                        .directory(workDir(jars).toFile());
                process = pb.start();
                Pattern sum = Pattern.compile("\\[\\s*(\\d+) tests (successful|failed)\\s*]");
                try (BufferedReader r = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        Matcher m = sum.matcher(line);
                        if (m.find()) {
                            if (m.group(2).equals("successful")) ok = Integer.parseInt(m.group(1));
                            else failed = Integer.parseInt(m.group(1));
                        }
                        String l = line;
                        SwingUtilities.invokeLater(() -> {
                            out.append(l + "\n");
                            out.setCaretPosition(out.getDocument().getLength());
                        });
                    }
                }
                process.waitFor();
            } catch (Exception e) {
                String msg = e.toString();
                SwingUtilities.invokeLater(() -> out.append("\nTestler başlatılamadı: " + msg + "\n"));
            }
            int okF = ok;
            int failedF = failed;
            SwingUtilities.invokeLater(() -> {
                again.setEnabled(true);
                if (okF >= 0 && failedF == 0) setBanner(true, "✔ " + okF + " testin hepsi başarılı.");
                else if (failedF > 0) setBanner(false, "✘ " + failedF + " test başarısız, " + okF + " başarılı. Çıktıya bakın.");
                else setBanner(false, "Testler tamamlanamadı. Çıktıya bakın.");
            });
        }, "pazartr-tests");
        t.setDaemon(true);
        t.start();
    }

    private void setBanner(Boolean good, String text) {
        banner.setText(text);
        banner.setBackground(good == null ? new Color(0xFFF4D6) : good ? new Color(0xD7F5DD) : new Color(0xFDE2E1));
        banner.setForeground(good == null ? new Color(0x7A4B00) : good ? new Color(0x14632B) : new Color(0x8A1C1C));
    }
}
