package tr.pazartr.ui.seller;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.GridLayout;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.JPanel;
import javax.swing.JScrollPane;

import tr.pazartr.db.TableData;
import tr.pazartr.ui.AppContext;
import tr.pazartr.ui.BarChart;
import tr.pazartr.ui.DataTable;
import tr.pazartr.ui.Refreshable;
import tr.pazartr.ui.Ui;

/** Seller 3.4: scorecard, per-listing viewer/favourite counts, monthly revenue trend. (Kaan, B7) */
public final class StoreStatsPanel extends Refreshable {

    private final AppContext ctx;
    private final DataTable card = new DataTable();
    private final DataTable perListing = new DataTable();
    private final DataTable monthly = new DataTable();
    private final BarChart chart = new BarChart("TL", new String[] {"Aylık ciro"}, new Color[] {new Color(0x2E7D32)});

    public StoreStatsPanel(AppContext ctx) {
        super(new BorderLayout());
        this.ctx = ctx;
        JScrollPane cardScroll = new JScrollPane(card);
        cardScroll.setPreferredSize(new java.awt.Dimension(100, 60));
        cardScroll.setBorder(BorderFactory.createTitledBorder("Mağaza karnesi"));

        JScrollPane lst = new JScrollPane(perListing);
        lst.setBorder(BorderFactory.createTitledBorder("İlan bazında görüntüleyen kişi ve favori sayısı"));
        JPanel trend = new JPanel(new BorderLayout());
        trend.setBorder(BorderFactory.createTitledBorder("Aylık ciro trendi"));
        trend.add(new JScrollPane(monthly), BorderLayout.WEST);
        trend.add(new JScrollPane(chart), BorderLayout.CENTER);

        JPanel grid = new JPanel(new GridLayout(2, 1, 6, 6));
        grid.add(lst);
        grid.add(trend);

        JPanel north = new JPanel(new BorderLayout());
        north.add(Ui.row(Ui.title("Performans ve İstatistik"), Ui.button("Yenile", () -> Ui.attempt(this, this::refresh))),
                BorderLayout.NORTH);
        north.add(cardScroll, BorderLayout.CENTER);
        add(north, BorderLayout.NORTH);
        add(grid, BorderLayout.CENTER);
    }

    @Override
    public void refresh() {
        card.setData(ctx.stats.scorecard(ctx.userId()));
        perListing.setData(ctx.stats.perListing(ctx.userId()));
        TableData m = ctx.stats.monthlyRevenue(ctx.userId());
        monthly.setData(m);
        List<BarChart.Group> g = new ArrayList<>();
        for (Object[] r : m.rows()) g.add(new BarChart.Group((String) r[0], new double[] {((BigDecimal) r[2]).doubleValue()}));
        chart.setGroups(g, false);
    }
}
