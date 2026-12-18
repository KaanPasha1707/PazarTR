package tr.pazartr.ui.customer;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextField;

import tr.pazartr.service.Models.Category;
import tr.pazartr.service.Models.IlanTipi;
import tr.pazartr.service.SearchService.Criteria;
import tr.pazartr.service.SearchService.Sort;
import tr.pazartr.ui.AddressFields;
import tr.pazartr.ui.AppContext;
import tr.pazartr.ui.DataTable;
import tr.pazartr.ui.Refreshable;
import tr.pazartr.ui.Ui;

/** Customer 2.1: category tree, location, price and technical filters, sorting. (Kaan, B4) */
public final class SearchPanel extends Refreshable {

    private final AppContext ctx;
    private final DataTable table = new DataTable();
    private final JLabel count = new JLabel();
    private final JComboBox<Object> kategori = new JComboBox<>();
    private final JTextField text = new JTextField(14);
    private final AddressFields konum;
    private final JTextField minFiyat = new JTextField(8);
    private final JTextField maxFiyat = new JTextField(8);
    private final JComboBox<Sort> sort = new JComboBox<>(Sort.values());

    private final CardLayout techCards = new CardLayout();
    private final JPanel tech = new JPanel(techCards);
    private final JTextField marka = new JTextField(10);
    private final JTextField model = new JTextField(10);
    private final JTextField minYil = new JTextField(5);
    private final JTextField maxKm = new JTextField(8);
    private final JComboBox<String> yakit = new JComboBox<>(new String[] {"", "Benzin", "Dizel", "LPG", "Hibrit", "Elektrik"});
    private final JComboBox<String> vites = new JComboBox<>(new String[] {"", "Manuel", "Otomatik", "Yarı Otomatik"});
    private final JComboBox<String> islem = new JComboBox<>(new String[] {"", "Satilik", "Kiralik"});
    private final JTextField minM2 = new JTextField(5);
    private final JComboBox<String> oda = new JComboBox<>(new String[] {"", "1+0", "1+1", "2+1", "3+1", "3+2", "4+1", "4+2", "5+1", "6+"});
    private final JComboBox<String> urun = new JComboBox<>(new String[] {"", "Sifir", "IkinciEl"});
    private final JCheckBox pg = new JCheckBox("Sadece Param Güvende");
    private boolean loaded;

    public SearchPanel(AppContext ctx) {
        super(new BorderLayout());
        this.ctx = ctx;
        konum = new AddressFields(ctx.addresses, true);
        konum.il.setEditable(true);
        konum.ilce.setEditable(true);
        konum.mahalle.setEditable(true);

        Ui.Form f = new Ui.Form().add("Kategori:", kategori).add("Kelime:", text);
        konum.addTo(f, false);
        f.add("Min fiyat:", minFiyat).add("Max fiyat:", maxFiyat).add("Sırala:", sort);

        tech.add(new JPanel(), "none");
        tech.add(new Ui.Form().add("Marka:", marka).add("Model:", model).add("Min model yılı:", minYil)
                .add("Max km:", maxKm).add("Yakıt:", yakit).add("Vites:", vites), IlanTipi.Vasita.name());
        tech.add(new Ui.Form().add("İşlem:", islem).add("Min net m²:", minM2).add("Oda:", oda), IlanTipi.Emlak.name());
        tech.add(new Ui.Form().add("Ürün durumu:", urun).add("", pg), IlanTipi.IkinciEl.name());
        tech.setBorder(BorderFactory.createTitledBorder("Teknik özellikler"));
        f.full(tech);
        f.full(Ui.row(Ui.button("Ara", () -> Ui.attempt(this, this::refresh)), Ui.button("Temizle", this::clear)));
        kategori.addActionListener(e -> techCards.show(tech, techKey()));
        text.addActionListener(e -> Ui.attempt(this, this::refresh));

        JPanel left = new JPanel(new BorderLayout());
        left.add(Ui.title("İlan Keşfi"), BorderLayout.NORTH);
        left.add(new JScrollPane(f), BorderLayout.CENTER);

        JPanel right = new JPanel(new BorderLayout());
        right.add(new JScrollPane(table), BorderLayout.CENTER);
        right.add(Ui.row(count, new JLabel("  (çift tıklayarak ilan detayını açın)"),
                Ui.button("Detay", () -> { if (table.selectedId() != null) open(table.selectedId()); })), BorderLayout.SOUTH);
        table.onDoubleClick(this::open);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
        split.setDividerLocation(360);
        add(split, BorderLayout.CENTER);
    }

    private void open(int id) {
        new ListingDetailDialog(this, ctx, id).setVisible(true);
        Ui.attempt(this, this::refresh);
    }

    private String techKey() {
        Object o = kategori.getSelectedItem();
        if (!(o instanceof Category c)) return "none";
        IlanTipi t = IlanTipi.ofRoot(c.rootId());
        return t == null ? "none" : t.name();
    }

    private void clear() {
        for (JTextField t : new JTextField[] {text, minFiyat, maxFiyat, marka, model, minYil, maxKm, minM2}) t.setText("");
        for (JComboBox<?> b : List.of(yakit, vites, islem, oda, urun, konum.il)) b.setSelectedIndex(0);
        kategori.setSelectedIndex(0);
        pg.setSelected(false);
    }

    private static String sel(JComboBox<String> b) {
        Object v = b.isEditable() ? b.getEditor().getItem() : b.getSelectedItem();
        return v == null || v.toString().isBlank() ? null : v.toString();
    }

    @Override
    public void refresh() {
        if (!loaded) {
            kategori.addItem("(Tüm kategoriler)");
            for (Category c : ctx.categories.tree()) kategori.addItem(c);
            loaded = true;
        }
        Object k = kategori.getSelectedItem();
        String key = techKey();
        boolean v = key.equals("Vasita");
        boolean e = key.equals("Emlak");
        boolean ie = key.equals("IkinciEl");
        Criteria c = new Criteria(k instanceof Category cat ? cat.id() : null, text.getText(),
                konum.il(), konum.ilce(), konum.mahalle(),
                minFiyat.getText().isBlank() ? null : Ui.parseMoney(minFiyat.getText()),
                maxFiyat.getText().isBlank() ? null : Ui.parseMoney(maxFiyat.getText()),
                v ? marka.getText() : null, v ? model.getText() : null, v ? Ui.parseIntOrNull(minYil.getText()) : null,
                v ? Ui.parseIntOrNull(maxKm.getText()) : null, v ? sel(yakit) : null, v ? sel(vites) : null,
                e ? sel(islem) : null, e ? Ui.parseIntOrNull(minM2.getText()) : null, e ? sel(oda) : null,
                ie ? sel(urun) : null, ie && pg.isSelected(), (Sort) sort.getSelectedItem(), 500);
        table.setData(ctx.search.search(c));
        count.setText(table.data().size() + " ilan" + (table.data().size() == 500 ? " (ilk 500)" : ""));
    }
}
