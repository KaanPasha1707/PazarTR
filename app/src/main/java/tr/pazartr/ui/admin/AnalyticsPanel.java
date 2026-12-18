package tr.pazartr.ui.admin;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Font;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingWorker;

import tr.pazartr.db.TableData;
import tr.pazartr.service.AnalyticsService.BenchmarkResult;
import tr.pazartr.service.AnalyticsService.ViewerFilter;
import tr.pazartr.ui.AddressFields;
import tr.pazartr.ui.AppContext;
import tr.pazartr.ui.BarChart;
import tr.pazartr.ui.DataTable;
import tr.pazartr.ui.Refreshable;
import tr.pazartr.ui.Ui;

/** Admin 4.3 analytic reports + indexed vs. non-indexed execution plan comparison. (Kaan, B8) */
public final class AnalyticsPanel extends Refreshable {

    private static final String[] REPORTS = {
        "1. Kategori bazında son 30 gün satış süresi ve ciro",
        "2. Fırsat ilanları (kategori + il ortalamasının altında)",
        "3. Kategori içinde en çok görüntülenen / favorilenen",
        "4. İlanı görüntüleyen kullanıcılar (filtreli)",
        "5. Mağaza performans karnesi",
        "6. Fiyat düşüşünün görüntülenmeye etkisi (±7 gün)",
        "7. Ana kategori aylık ciro ve değişim",
        "8. Görüntülenmeden satışa dönüşüm oranı",
        "9. İndeksli / indekssiz sorgu performansı (Execution Plan)",
    };

    private final AppContext ctx;
    private final JList<String> list = new JList<>(REPORTS);
    private final DataTable table = new DataTable();
    private final DataTable table2 = new DataTable();
    private final JScrollPane singleScroll = new JScrollPane();
    private final JScrollPane twoScroll = new JScrollPane();
    private final JLabel status = new JLabel(" ");
    private final CardLayout paramCards = new CardLayout();
    private final JPanel params = new JPanel(paramCards);
    private final CardLayout resultCards = new CardLayout();
    private final JPanel results = new JPanel(resultCards);

    // report 3
    private final JSpinner topN = new JSpinner(new SpinnerNumberModel(3, 1, 50, 1));
    // report 4
    private final JTextField ilanId = new JTextField(8);
    private final AddressFields konum;
    private final JComboBox<String> cihaz = new JComboBox<>(new String[] {"", "Masaustu", "Mobil", "Tablet"});
    private final JTextField from = new JTextField(10);
    private final JTextField to = new JTextField(10);
    // report 9
    private final BarChart chart = new BarChart("ms", new String[] {"İndeksli", "İndekssiz"},
            new Color[] {new Color(0x1565C0), new Color(0xC62828)});
    private final DataTable benchTable = new DataTable();
    private final JTextArea planText = new JTextArea();
    private List<BenchmarkResult> lastBench = List.of();

    public AnalyticsPanel(AppContext ctx) {
        super(new BorderLayout());
        this.ctx = ctx;
        konum = new AddressFields(ctx.addresses, true);
        konum.il.setEditable(true);
        konum.ilce.setEditable(true);
        konum.mahalle.setEditable(true);

        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) select(); });

        params.add(Ui.row(Ui.button("Çalıştır", this::runSelected)), "plain");
        params.add(Ui.row(new JLabel("İlk"), topN, new JLabel("sıra"), Ui.button("Çalıştır", this::runSelected)), "top");
        Ui.Form f4 = new Ui.Form().add("İlan No:", Ui.row(ilanId, Ui.button("En çok görüntüleneni seç", () ->
                Ui.attempt(this, () -> ilanId.setText(String.valueOf(ctx.analytics.mostViewedListing()))))));
        konum.addTo(f4, false);
        f4.add("Cihaz:", cihaz).add("Başlangıç (yyyy-aa-gg):", from).add("Bitiş (yyyy-aa-gg, hariç):", to);
        f4.full(Ui.row(Ui.button("Çalıştır", this::runSelected)));
        params.add(f4, "viewers");
        params.add(Ui.row(Ui.button("Karşılaştırmayı Çalıştır", this::runSelected),
                Ui.button("CSV Kaydet", this::saveCsv),
                new JLabel("  İndeksler bir transaction içinde DROP edilip ölçüm sonrası ROLLBACK ile geri gelir.")), "bench");

        // A Swing component has ONE parent: the result table is moved between these two scroll panes
        // in select(), depending on whether the report has a second (province) table.
        results.add(singleScroll, "table");
        JSplitPane two = new JSplitPane(JSplitPane.VERTICAL_SPLIT, twoScroll, new JScrollPane(table2));
        two.setResizeWeight(0.65);
        results.add(two, "two");
        planText.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        planText.setEditable(false);
        benchTable.getSelectionModel().addListSelectionListener(e -> showPlans());
        JSplitPane benchTop = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(chart), new JScrollPane(benchTable));
        benchTop.setResizeWeight(0.6);
        JSplitPane bench = new JSplitPane(JSplitPane.VERTICAL_SPLIT, benchTop, new JScrollPane(planText));
        bench.setResizeWeight(0.6);
        results.add(bench, "bench");

        JPanel right = new JPanel(new BorderLayout());
        params.setBorder(BorderFactory.createTitledBorder("Parametreler"));
        right.add(params, BorderLayout.NORTH);
        right.add(results, BorderLayout.CENTER);
        right.add(status, BorderLayout.SOUTH);

        JPanel left = new JPanel(new BorderLayout());
        left.add(Ui.title("Analitik Raporlar"), BorderLayout.NORTH);
        left.add(new JScrollPane(list), BorderLayout.CENTER);
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
        split.setDividerLocation(330);
        add(split, BorderLayout.CENTER);
        list.setSelectedIndex(0);
    }

    private void select() {
        int i = list.getSelectedIndex();
        paramCards.show(params, switch (i) {
            case 2 -> "top";
            case 3 -> "viewers";
            case 8 -> "bench";
            default -> "plain";
        });
        if (i == 3) twoScroll.setViewportView(table);
        else singleScroll.setViewportView(table);
        resultCards.show(results, i == 3 ? "two" : i == 8 ? "bench" : "table");
    }

    private void runSelected() {
        int i = list.getSelectedIndex();
        if (i == 8) {
            runBenchmark();
            return;
        }
        Ui.attempt(this, () -> {
            long t0 = System.nanoTime();
            TableData d = switch (i) {
                case 0 -> ctx.analytics.categorySales30d();
                case 1 -> ctx.analytics.opportunities();
                case 2 -> ctx.analytics.rankingInCategory((Integer) topN.getValue());
                case 3 -> viewers();
                case 4 -> ctx.analytics.storeScorecard();
                case 5 -> ctx.analytics.priceDropEffect();
                case 6 -> ctx.analytics.monthlyRevenue();
                case 7 -> ctx.analytics.conversion();
                default -> throw new IllegalStateException();
            };
            table.setData(d);
            status.setText(d.size() + " satır · " + (System.nanoTime() - t0) / 1_000_000 + " ms");
        });
    }

    private TableData viewers() {
        Integer id = Ui.parseIntOrNull(ilanId.getText());
        if (id == null) throw new tr.pazartr.service.BusinessException("İlan No girin.");
        ViewerFilter f = new ViewerFilter(konum.il(), konum.ilce(), konum.mahalle(), (String) cihaz.getSelectedItem(),
                date(from.getText()), date(to.getText()));
        table2.setData(ctx.analytics.viewersByProvince(id, f));
        return ctx.analytics.viewers(id, f);
    }

    private static OffsetDateTime date(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return LocalDate.parse(s.strip()).atStartOfDay(ZoneId.systemDefault()).toOffsetDateTime();
        } catch (java.time.format.DateTimeParseException e) {
            throw new tr.pazartr.service.BusinessException("Tarih yyyy-aa-gg biçiminde olmalı: " + s);
        }
    }

    private void runBenchmark() {
        status.setText("Ölçülüyor... (" + ctx.analytics.logRowCount() + " log satırı, her sorgu 3 kez)");
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<List<BenchmarkResult>, Void>() {
            @Override
            protected List<BenchmarkResult> doInBackground() {
                return ctx.analytics.benchmark(3);
            }

            @Override
            protected void done() {
                setCursor(Cursor.getDefaultCursor());
                Ui.attempt(AnalyticsPanel.this, () -> {
                    try {
                        lastBench = get();
                    } catch (java.util.concurrent.ExecutionException e) {
                        throw (e.getCause() instanceof RuntimeException re) ? re : e;
                    }
                    showBenchmark();
                });
            }
        }.execute();
    }

    private void showBenchmark() {
        List<BarChart.Group> g = new ArrayList<>();
        List<Object[]> rows = new ArrayList<>();
        for (BenchmarkResult r : lastBench) {
            g.add(new BarChart.Group(r.c().name(), new double[] {r.indexed().executionMs(), r.noIndex().executionMs()}));
            rows.add(new Object[] {r.c().name(), r.indexed().executionMs(), r.noIndex().executionMs(),
                    Math.round(r.speedup() * 10) / 10.0, r.indexed().totalCost(), r.noIndex().totalCost(),
                    r.indexed().topNode(), r.noIndex().topNode()});
        }
        chart.setGroups(g, true);
        benchTable.setData(new TableData(List.of("Sorgu", "İndeksli (ms)", "İndekssiz (ms)", "Hızlanma (x)",
                "İndeksli Maliyet", "İndekssiz Maliyet", "İndeksli Plan", "İndekssiz Plan"), rows));
        status.setText("Execution Time = 3 EXPLAIN ANALYZE çalıştırmasının medyanı · "
                + ctx.analytics.logRowCount() + " log satırı");
        if (!rows.isEmpty()) benchTable.setRowSelectionInterval(0, 0);
    }

    private void showPlans() {
        int v = benchTable.getSelectedRow();
        if (v < 0 || lastBench.isEmpty()) return;
        BenchmarkResult r = lastBench.get(benchTable.convertRowIndexToModel(v));
        planText.setText("=== İNDEKSLİ ===\n" + r.indexed().text() + "\n=== İNDEKSSİZ ===\n" + r.noIndex().text());
        planText.setCaretPosition(0);
    }

    private void saveCsv() {
        if (lastBench.isEmpty()) {
            Ui.error(this, "Önce karşılaştırmayı çalıştırın.");
            return;
        }
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new java.io.File("indeks_karsilastirma.csv"));
        if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            Path p = fc.getSelectedFile().toPath();
            Ui.attempt(this, () -> Files.writeString(p,
                    tr.pazartr.service.AnalyticsService.toCsv(lastBench), StandardCharsets.UTF_8));
        }
    }

    @Override
    public void refresh() {
        // reports run on demand
    }
}
