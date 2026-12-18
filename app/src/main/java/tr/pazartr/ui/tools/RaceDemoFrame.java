package tr.pazartr.ui.tools;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.util.ArrayList;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;

import tr.pazartr.db.Database;
import tr.pazartr.db.TableData;
import tr.pazartr.service.RaceDemo;
import tr.pazartr.ui.DataTable;

/** Shows {@link RaceDemo}: 4 buyers, 1 listing, exactly 1 order. */
public final class RaceDemoFrame extends JFrame {

    private final JTextArea log = new JTextArea();
    private final DataTable table = new DataTable();
    private final JLabel banner = new JLabel(" ");
    private final JButton again = new JButton("Tekrar çalıştır");
    private final Database db;

    public RaceDemoFrame(Database db) {
        super("PazarTR · Eşzamanlılık gösterisi: 4 alıcı, 1 ilan");
        this.db = db;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JLabel head = new JLabel("<html><body style='width:760px'><b style='font-size:13px'>Aynı anda satın alma</b><br>"
                + "Uygulamanın gerçek satın alma kodu (OrderService.purchase) 4 ayrı iş parçacığında, 4 ayrı "
                + "transaction olarak <b>aynı anda</b> çalışır. İlan satırındaki <code>SELECT … FOR UPDATE</code> kilidi "
                + "sayesinde yalnızca biri satın alır; diğer üçü \"İlan artık satışta değil\" hatası alır ve "
                + "paraları cüzdanlarında kalır. Sonunda kazanan alıcıya iade yapılır ve test ilanı pasife alınır.</body></html>");
        head.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        log.setEditable(false);
        log.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        log.setLineWrap(true);
        log.setWrapStyleWord(true);
        banner.setOpaque(true);
        banner.setFont(banner.getFont().deriveFont(Font.BOLD, 15f));
        banner.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        again.addActionListener(e -> start());
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(log), new JScrollPane(table));
        split.setResizeWeight(0.55);
        JPanel south = new JPanel(new BorderLayout());
        south.add(banner, BorderLayout.CENTER);
        south.add(again, BorderLayout.EAST);
        JPanel root = new JPanel(new BorderLayout());
        root.add(head, BorderLayout.NORTH);
        root.add(split, BorderLayout.CENTER);
        root.add(south, BorderLayout.SOUTH);
        setContentPane(root);
        setPreferredSize(new Dimension(980, 640));
        pack();
        setLocationRelativeTo(null);
        start();
    }

    private void start() {
        again.setEnabled(false);
        log.setText("");
        table.setData(new TableData(List.of(), List.of()));
        banner.setText("⏳ Çalışıyor…");
        banner.setBackground(new Color(0xFFF4D6));
        banner.setForeground(new Color(0x7A4B00));
        Thread t = new Thread(() -> {
            try {
                RaceDemo.Report r = RaceDemo.run(db, s -> SwingUtilities.invokeLater(() -> log.append(s + "\n")));
                List<Object[]> rows = new ArrayList<>();
                for (RaceDemo.Buyer b : r.buyers()) {
                    rows.add(new Object[] {b.email(), b.won() ? "✔ Satın aldı" : "✘ Reddedildi", b.message(), b.before(), b.after()});
                }
                TableData d = new TableData(List.of("Alıcı", "Sonuç", "Mesaj", "Bakiye (önce)", "Bakiye (sonra, iade öncesi)"), rows);
                SwingUtilities.invokeLater(() -> {
                    table.setData(d);
                    boolean good = r.winners() == 1;
                    banner.setText(good ? "✔ 4 alıcıdan tam olarak 1'i satın aldı. Kilit çalışıyor."
                            : "✘ Beklenmeyen sonuç: " + r.winners() + " kazanan.");
                    banner.setBackground(good ? new Color(0xD7F5DD) : new Color(0xFDE2E1));
                    banner.setForeground(good ? new Color(0x14632B) : new Color(0x8A1C1C));
                    again.setEnabled(true);
                });
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : e.toString();
                SwingUtilities.invokeLater(() -> {
                    log.append("\nHATA: " + msg + "\n");
                    banner.setText("Gösteri tamamlanamadı: " + msg);
                    banner.setBackground(new Color(0xFDE2E1));
                    again.setEnabled(true);
                });
            }
        }, "pazartr-race");
        t.setDaemon(true);
        t.start();
    }
}
