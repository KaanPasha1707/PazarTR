package tr.pazartr.ui.console;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextPane;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;

import tr.pazartr.db.Database;
import tr.pazartr.ui.DataTable;
import tr.pazartr.ui.Ui;

/**
 * A small psql inside the app: pick a ready-made demo query on the left (or type your own),
 * press Ctrl+Enter, see the result tables, EXPLAIN plans and error messages. Every window is its
 * own database session, so two windows show row locking (scenarios C3-C6).
 */
public final class SqlConsoleFrame extends JFrame {

    private static int opened;
    private static final java.util.Set<SqlConsoleFrame> OPEN = new java.util.LinkedHashSet<>();

    /** Closes every console (used before "reset data"). */
    public static void closeAll() {
        for (SqlConsoleFrame f : new java.util.ArrayList<>(OPEN)) {
            f.session.close();
            f.dispose();
        }
        OPEN.clear();
    }

    private final SqlSession session;
    private final JTextArea editor = new JTextArea();
    private final JTextPane messages = new JTextPane();
    private final JTabbedPane results = new JTabbedPane();
    private final JLabel txState = new JLabel();
    private final JLabel explain = new JLabel();
    private final JLabel verdict = new JLabel(" ");
    private final JButton runBtn = new JButton("▶ Çalıştır  (Ctrl+Enter)");
    private final JButton stopBtn = new JButton("■ Durdur");
    private final JButton commitBtn = new JButton("COMMIT");
    private final JButton rollbackBtn = new JButton("ROLLBACK");
    private DemoScenarios.Scenario current;
    private boolean running;

    public SqlConsoleFrame(Database db) throws java.sql.SQLException {
        session = new SqlSession(db);
        int no = ++opened;
        setTitle("PazarTR · SQL Konsolu " + no + "  —  oturum PID " + session.pid());
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                if (session.tx() != SqlSession.Tx.IDLE
                        && !Ui.confirm(results, "Bu pencerede açık bir transaction var. Kapatırsanız geri alınacak (ROLLBACK). Kapatılsın mı?")) {
                    return;
                }
                session.close();
                OPEN.remove(SqlConsoleFrame.this);
                dispose();
            }
        });
        OPEN.add(this);

        // ---- left: scenario tree
        DefaultMutableTreeNode root = new DefaultMutableTreeNode("Hazır sorgular");
        Map<String, DefaultMutableTreeNode> groups = new LinkedHashMap<>();
        List<DemoScenarios.Scenario> all = DemoScenarios.all();
        for (DemoScenarios.Scenario s : all) {
            groups.computeIfAbsent(s.group(), g -> {
                DefaultMutableTreeNode n = new DefaultMutableTreeNode(g);
                root.add(n);
                return n;
            }).add(new DefaultMutableTreeNode(s));
        }
        JTree tree = new JTree(new DefaultTreeModel(root));
        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        for (int i = 0; i < tree.getRowCount(); i++) tree.expandRow(i);
        tree.addTreeSelectionListener(e -> {
            Object o = ((DefaultMutableTreeNode) e.getPath().getLastPathComponent()).getUserObject();
            if (o instanceof DemoScenarios.Scenario s) load(s);
        });
        JPanel left = new JPanel(new BorderLayout());
        JLabel lt = new JLabel("<html><b>Hazır demo sorguları</b><br><span style='color:#555'>Birini seçin, "
                + "sonra ▶ Çalıştır.</span></html>");
        lt.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        left.add(lt, BorderLayout.NORTH);
        left.add(new JScrollPane(tree), BorderLayout.CENTER);
        left.setPreferredSize(new Dimension(380, 600));

        // ---- right top: explanation + editor + buttons
        explain.setVerticalAlignment(JLabel.TOP);
        explain.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        explain.setText("<html><body style='width:760px'><b>SQL Konsolu</b> — soldan hazır bir sorgu seçin ya da kendi SQL'inizi yazın. "
                + "Birden çok komut <code>;</code> ile ayrılabilir. psql komutları: <code>\\dt</code>, "
                + "<code>\\d ilan</code>, <code>\\di</code>, <code>\\dT</code>, <code>\\?</code>.</html>");
        editor.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));
        editor.setTabSize(4);
        editor.setText("-- Örnek: \n\\dt\n");
        editor.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.CTRL_DOWN_MASK), "run");
        editor.getActionMap().put("run", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                run(editor.getText());
            }
        });
        runBtn.addActionListener(e -> run(editor.getText()));
        stopBtn.addActionListener(e -> session.cancel());
        commitBtn.addActionListener(e -> run("COMMIT;"));
        rollbackBtn.addActionListener(e -> run("ROLLBACK;"));
        JButton clear = Ui.button("Mesajları temizle", () -> messages.setText(""));
        runBtn.setFont(runBtn.getFont().deriveFont(Font.BOLD));
        stopBtn.setEnabled(false);
        txState.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 6));
        JPanel buttons = new JPanel(new BorderLayout());
        buttons.add(Ui.row(runBtn, stopBtn, commitBtn, rollbackBtn, clear), BorderLayout.WEST);
        buttons.add(txState, BorderLayout.EAST);
        verdict.setOpaque(true);
        verdict.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        verdict.setFont(verdict.getFont().deriveFont(Font.BOLD, 13f));

        JPanel top = new JPanel(new BorderLayout());
        top.add(explain, BorderLayout.NORTH);
        top.add(new JScrollPane(editor), BorderLayout.CENTER);
        JPanel under = new JPanel(new BorderLayout());
        under.add(buttons, BorderLayout.NORTH);
        under.add(verdict, BorderLayout.SOUTH);
        top.add(under, BorderLayout.SOUTH);

        // ---- right bottom: messages + results
        messages.setEditable(false);
        messages.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        results.addTab("Mesajlar", new JScrollPane(messages));

        JSplitPane right = new JSplitPane(JSplitPane.VERTICAL_SPLIT, top, results);
        right.setResizeWeight(0.42);
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
        split.setResizeWeight(0.0);
        left.setMinimumSize(new Dimension(300, 100));
        setContentPane(split);
        setPreferredSize(new Dimension(1280, 820));
        pack();
        split.setDividerLocation(380);
        setLocation(40 + 40 * ((no - 1) % 6), 40 + 30 * ((no - 1) % 6));
        refreshState();
        append(SqlSession.Kind.INFO, "Bağlandı. Bu pencere ayrı bir veritabanı oturumudur (PID " + session.pid()
                + "). Komutlar otomatik commit edilir; BEGIN yazarsanız COMMIT/ROLLBACK'e kadar transaction açık kalır.\n");

        // pre-select the first scenario so a new window is immediately useful
        tree.setSelectionPath(new TreePath(((DefaultMutableTreeNode) root.getFirstChild().getChildAt(0)).getPath()));
    }

    private void load(DemoScenarios.Scenario s) {
        if (running) return;
        current = s;
        editor.setText(s.sql());
        editor.setCaretPosition(0);
        String win = switch (s.window()) {
            case 1 -> "<br><b style='color:#1a5fb4'>▶ Bu adımı 1. SQL konsolu penceresinde çalıştırın.</b>";
            case 2 -> "<br><b style='color:#a51d2d'>▶ Bu adımı 2. SQL konsolu penceresinde çalıştırın.</b>";
            default -> "";
        };
        String expect = s.expect().error()
                ? "<br><span style='color:#a51d2d'><b>Beklenen:</b> HATA (kural işlemi reddetmeli).</span>"
                : "";
        explain.setText("<html><body style='width:760px'><b>" + esc(s.title()) + "</b><br>" + esc(s.explain()) + expect + win + "</html>");
        setVerdict(null, null);
    }

    private void run(String sql) {
        if (running || sql.isBlank()) return;
        running = true;
        DemoScenarios.Scenario scenario = current != null && sql.equals(current.sql()) ? current : null;
        while (results.getTabCount() > 1) results.removeTabAt(1);
        results.setSelectedIndex(0);
        setVerdict(null, null);
        append(SqlSession.Kind.INFO, "\n── " + LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))
                + (scenario != null ? "  " + scenario.title() : "") + " ──\n");
        runBtn.setEnabled(false);
        commitBtn.setEnabled(false);
        rollbackBtn.setEnabled(false);
        stopBtn.setEnabled(true);
        long started = System.currentTimeMillis();
        Timer timer = new Timer(500, e -> {
            long s = (System.currentTimeMillis() - started) / 1000;
            if (s >= 1) {
                txState.setText("<html><b style='color:#b5651d'>⏳ Çalışıyor… " + s + " sn</b>"
                        + (s >= 2 ? " — başka bir oturumun kilidini bekliyor olabilir" : "") + "</html>");
            }
        });
        timer.start();

        new SwingWorker<SqlSession.Result, SqlSession.Output>() {
            @Override
            protected SqlSession.Result doInBackground() {
                return session.run(sql, this::publish);
            }

            @Override
            protected void process(List<SqlSession.Output> chunks) {
                chunks.forEach(SqlConsoleFrame.this::show);
            }

            @Override
            protected void done() {
                timer.stop();
                running = false;
                runBtn.setEnabled(true);
                commitBtn.setEnabled(true);
                rollbackBtn.setEnabled(true);
                stopBtn.setEnabled(false);
                try {
                    SqlSession.Result r = get();
                    long ms = System.currentTimeMillis() - started;
                    append(r.ok() ? SqlSession.Kind.OK : SqlSession.Kind.INFO,
                            (r.ok() ? "Bitti" : "Durdu (hata)") + " — " + ms + " ms\n");
                    if (scenario != null) {
                        boolean good = scenario.expect().matches(r);
                        if (scenario.expect().error()) {
                            setVerdict(good, good ? "✔ Beklenen hata alındı: kural çalıştı, veritabanı işlemi reddetti."
                                    : r.ok() ? "✘ Hata bekleniyordu ama işlem başarılı oldu." : "✘ Farklı bir hata alındı.");
                        } else {
                            setVerdict(good, good ? "✔ Başarılı." : "✘ Beklenmeyen hata.");
                        }
                    }
                } catch (Exception ex) {
                    append(SqlSession.Kind.ERROR, "Beklenmeyen hata: " + ex + "\n");
                }
                refreshState();
            }
        }.execute();
    }

    private void show(SqlSession.Output o) {
        switch (o.kind()) {
            case TABLE -> {
                append(SqlSession.Kind.OK, o.text() + "\n");
                DataTable t = new DataTable();
                t.setData(o.table());
                t.setAutoResizeMode(o.table().columns().size() > 6 ? DataTable.AUTO_RESIZE_OFF : DataTable.AUTO_RESIZE_ALL_COLUMNS);
                if (o.table().columns().size() > 6) {
                    for (int i = 0; i < t.getColumnCount(); i++) t.getColumnModel().getColumn(i).setPreferredWidth(150);
                }
                String head = o.text().split(":")[0];
                String name = head.matches("[A-Z]+") || head.length() > 20 ? "Sonuç " + results.getTabCount() : head;
                results.addTab(name + " (" + o.table().size() + ")", new JScrollPane(t));
                results.setSelectedIndex(results.getTabCount() - 1);
            }
            case PLAN -> {
                append(SqlSession.Kind.OK, "EXPLAIN planı → '" + "Plan " + results.getTabCount() + "' sekmesinde\n");
                JTextArea plan = new JTextArea(o.text());
                plan.setEditable(false);
                plan.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
                results.addTab("Plan " + results.getTabCount(), new JScrollPane(plan));
                results.setSelectedIndex(results.getTabCount() - 1);
            }
            case ERROR -> {
                append(SqlSession.Kind.ERROR, o.text() + "\n");
                results.setSelectedIndex(0);
            }
            default -> append(o.kind(), o.text() + "\n");
        }
    }

    private void setVerdict(Boolean good, String text) {
        if (good == null) {
            verdict.setText(" ");
            verdict.setBackground(getBackground());
            return;
        }
        verdict.setText(text);
        verdict.setBackground(good ? new Color(0xD7F5DD) : new Color(0xFDE2E1));
        verdict.setForeground(good ? new Color(0x14632B) : new Color(0x8A1C1C));
    }

    private void refreshState() {
        switch (session.tx()) {
            case OPEN -> txState.setText("<html><b style='color:#1a5fb4'>● Transaction AÇIK</b> "
                    + "(COMMIT veya ROLLBACK bekliyor)</html>");
            case FAILED -> txState.setText("<html><b style='color:#a51d2d'>● Transaction HATALI</b> — ROLLBACK yapın</html>");
            default -> txState.setText("<html><span style='color:#2a7a3a'>● Otomatik commit</span> (açık transaction yok)</html>");
        }
    }

    private void append(SqlSession.Kind kind, String text) {
        StyledDocument doc = messages.getStyledDocument();
        SimpleAttributeSet a = new SimpleAttributeSet();
        switch (kind) {
            case ERROR -> { StyleConstants.setForeground(a, new Color(0xB00020)); StyleConstants.setBold(a, true); }
            case OK -> StyleConstants.setForeground(a, new Color(0x1E6B34));
            case NOTICE -> StyleConstants.setForeground(a, new Color(0x9A5B00));
            default -> StyleConstants.setForeground(a, new Color(0x333333));
        }
        try {
            doc.insertString(doc.getLength(), text, a);
        } catch (BadLocationException ignored) {
            // cannot happen at end of document
        }
        SwingUtilities.invokeLater(() -> messages.setCaretPosition(doc.getLength()));
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** For layout checks in tests. */
    JComponent resultsPane() {
        return results;
    }
}
