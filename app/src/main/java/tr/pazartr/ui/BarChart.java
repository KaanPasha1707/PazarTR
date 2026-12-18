package tr.pazartr.ui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JPanel;

/**
 * Minimal grouped horizontal bar chart (no external libraries). Each group has one bar per
 * series. Optional log scale so 0.1 ms and 300 ms bars are both readable.
 */
public final class BarChart extends JPanel {

    public record Group(String label, double[] values) {
    }

    private final String[] series;
    private final Color[] colors;
    private final String unit;
    private List<Group> groups = new ArrayList<>();
    private boolean log = true;

    public BarChart(String unit, String[] series, Color[] colors) {
        this.unit = unit;
        this.series = series;
        this.colors = colors;
        setPreferredSize(new Dimension(600, 260));
        setBackground(Color.WHITE);
    }

    public void setGroups(List<Group> g, boolean logScale) {
        this.groups = g;
        this.log = logScale;
        repaint();
    }

    private double scale(double v) {
        return log ? Math.log10(1 + v * 10) : v;
    }

    @Override
    protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        Graphics2D g = (Graphics2D) g0;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        if (groups.isEmpty()) {
            g.setColor(Color.GRAY);
            g.drawString("Henüz ölçüm yok", 20, 30);
            return;
        }
        FontMetrics fm = g.getFontMetrics();
        int labelW = 0;
        for (Group gr : groups) labelW = Math.max(labelW, fm.stringWidth(gr.label()));
        labelW = Math.min(labelW + 12, getWidth() / 2);
        int left = labelW;
        int right = getWidth() - 90;
        int top = 28;
        int bar = 16;
        int gap = 10;
        double max = 0;
        for (Group gr : groups) for (double v : gr.values()) max = Math.max(max, scale(v));
        if (max <= 0) max = 1;

        // legend
        int lx = left;
        for (int s = 0; s < series.length; s++) {
            g.setColor(colors[s]);
            g.fillRect(lx, 8, 12, 12);
            g.setColor(Color.DARK_GRAY);
            g.drawString(series[s], lx + 16, 19);
            lx += fm.stringWidth(series[s]) + 36;
        }
        g.drawString(log ? "(logaritmik ölçek)" : "", lx, 19);

        int y = top;
        for (Group gr : groups) {
            g.setColor(Color.DARK_GRAY);
            String label = gr.label();
            while (fm.stringWidth(label) > labelW - 12 && label.length() > 4) label = label.substring(0, label.length() - 2);
            g.drawString(label, 4, y + bar * gr.values().length / 2 + fm.getAscent() / 2);
            for (int s = 0; s < gr.values().length; s++) {
                double v = gr.values()[s];
                int w = (int) Math.max(1, (right - left) * scale(v) / max);
                g.setColor(colors[s % colors.length]);
                g.fillRect(left, y, w, bar - 2);
                g.setColor(Color.BLACK);
                g.drawString(String.format(Ui.TR, "%.2f %s", v, unit), left + w + 4, y + bar - 4);
                y += bar;
            }
            y += gap;
        }
        g.setStroke(new BasicStroke(1));
        g.setColor(Color.LIGHT_GRAY);
        g.drawLine(left, top - 4, left, y - gap);
        if (getPreferredSize().height != y + 10) {
            setPreferredSize(new Dimension(getPreferredSize().width, y + 10));
            revalidate();
        }
    }
}
