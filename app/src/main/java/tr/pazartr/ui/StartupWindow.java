package tr.pazartr.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JWindow;
import javax.swing.SwingUtilities;

/** Small "PazarTR is starting…" window with a live status line (also used while resetting data). */
public final class StartupWindow extends JWindow {

    private final JLabel status = new JLabel("Başlatılıyor…");

    public StartupWindow(String title, String note) {
        JPanel p = new JPanel(new BorderLayout(0, 10));
        p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(0x2E4A7D), 2),
                BorderFactory.createEmptyBorder(18, 22, 18, 22)));
        p.setBackground(Color.WHITE);
        JLabel head = new JLabel("<html><span style='font-size:20px;color:#2E4A7D'><b>PazarTR</b></span><br>"
                + title + "</html>");
        JLabel n = new JLabel("<html><body style='width:400px;color:#555'>" + note + "</body></html>");
        status.setFont(status.getFont().deriveFont(Font.PLAIN, 13f));
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        JPanel mid = new JPanel(new BorderLayout(0, 6));
        mid.setOpaque(false);
        mid.add(status, BorderLayout.NORTH);
        mid.add(bar, BorderLayout.CENTER);
        p.add(head, BorderLayout.NORTH);
        p.add(mid, BorderLayout.CENTER);
        p.add(n, BorderLayout.SOUTH);
        setContentPane(p);
        setPreferredSize(new Dimension(480, 210));
        pack();
        setLocationRelativeTo(null);
    }

    /** Thread-safe. */
    public void status(String text) {
        SwingUtilities.invokeLater(() -> status.setText(text));
    }
}
