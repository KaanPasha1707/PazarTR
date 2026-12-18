package tr.pazartr.ui;

import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import tr.pazartr.db.DbErrors.DataException;
import tr.pazartr.service.BusinessException;

/** Small Swing helpers shared by all panels. */
public final class Ui {

    public static final Locale TR = Locale.of("tr", "TR");
    private static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private Ui() {
    }

    @FunctionalInterface
    public interface Action {
        void run() throws Exception;
    }

    /** Runs a UI action; business/database errors become a message box instead of a stack trace. */
    public static boolean attempt(Component parent, Action action) {
        try {
            action.run();
            return true;
        } catch (BusinessException | DataException e) {
            error(parent, e.getMessage());
        } catch (NumberFormatException e) {
            error(parent, "Sayısal bir alan hatalı: " + e.getMessage());
        } catch (Exception e) {
            e.printStackTrace();
            error(parent, "Beklenmeyen hata: " + e);
        }
        return false;
    }

    public static void error(Component parent, String msg) {
        JOptionPane.showMessageDialog(SwingUtilities.getWindowAncestor(parent), msg, "PazarTR", JOptionPane.ERROR_MESSAGE);
    }

    public static void info(Component parent, String msg) {
        JOptionPane.showMessageDialog(SwingUtilities.getWindowAncestor(parent), msg, "PazarTR", JOptionPane.INFORMATION_MESSAGE);
    }

    public static boolean confirm(Component parent, String msg) {
        return JOptionPane.showConfirmDialog(SwingUtilities.getWindowAncestor(parent), msg, "Onay",
                JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION;
    }

    public static String money(Object v) {
        if (v == null) return "";
        NumberFormat f = NumberFormat.getNumberInstance(TR);
        f.setMinimumFractionDigits(2);
        f.setMaximumFractionDigits(2);
        return f.format(v) + " TL";
    }

    public static String format(Object v) {
        if (v == null) return "";
        if (v instanceof OffsetDateTime t) return t.format(DT);
        if (v instanceof java.sql.Timestamp t) return t.toLocalDateTime().format(DT);
        if (v instanceof BigDecimal b) {
            NumberFormat f = NumberFormat.getNumberInstance(TR);
            f.setMinimumFractionDigits(b.scale() > 0 ? 2 : 0);
            f.setMaximumFractionDigits(2);
            return f.format(b);
        }
        if (v instanceof Boolean b) return b ? "Evet" : "Hayır";
        return v.toString();
    }

    /** Parses "1.250,50" or "1250.50" into BigDecimal. */
    public static BigDecimal parseMoney(String s) {
        if (s == null || s.isBlank()) throw new BusinessException("Tutar girin.");
        String t = s.strip().replace(" ", "").replace("TL", "");
        if (t.contains(",")) t = t.replace(".", "").replace(",", ".");
        try {
            return new BigDecimal(t);
        } catch (NumberFormatException e) {
            throw new BusinessException("Geçersiz tutar: " + s);
        }
    }

    public static Integer parseIntOrNull(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return Integer.parseInt(s.strip().replace(".", ""));
        } catch (NumberFormatException e) {
            throw new BusinessException("Geçersiz sayı: " + s);
        }
    }

    public static JButton button(String text, Runnable onClick) {
        JButton b = new JButton(text);
        b.addActionListener(e -> onClick.run());
        return b;
    }

    public static JPanel row(JComponent... items) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        for (JComponent c : items) p.add(c);
        return p;
    }

    public static JLabel title(String text) {
        JLabel l = new JLabel(text);
        l.setFont(l.getFont().deriveFont(java.awt.Font.BOLD, 15f));
        l.setBorder(BorderFactory.createEmptyBorder(4, 4, 8, 4));
        return l;
    }

    /** Two-column "label: field" form built with GridBagLayout. */
    public static final class Form extends JPanel {
        private int row;

        public Form() {
            super(new GridBagLayout());
            setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        }

        public Form add(String label, JComponent field) {
            GridBagConstraints l = new GridBagConstraints();
            l.gridx = 0;
            l.gridy = row;
            l.anchor = GridBagConstraints.LINE_END;
            l.insets = new Insets(3, 3, 3, 8);
            super.add(new JLabel(label), l);
            GridBagConstraints f = new GridBagConstraints();
            f.gridx = 1;
            f.gridy = row++;
            f.fill = GridBagConstraints.HORIZONTAL;
            f.weightx = 1;
            f.insets = new Insets(3, 0, 3, 3);
            super.add(field, f);
            return this;
        }

        public Form full(JComponent c) {
            GridBagConstraints f = new GridBagConstraints();
            f.gridx = 0;
            f.gridy = row++;
            f.gridwidth = 2;
            f.fill = GridBagConstraints.HORIZONTAL;
            f.insets = new Insets(6, 3, 3, 3);
            super.add(c, f);
            return this;
        }
    }
}
