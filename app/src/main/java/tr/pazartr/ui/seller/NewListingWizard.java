package tr.pazartr.ui.seller;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.swing.ButtonGroup;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.filechooser.FileNameExtensionFilter;

import tr.pazartr.service.BusinessException;
import tr.pazartr.service.Models.Address;
import tr.pazartr.service.Models.Category;
import tr.pazartr.service.Models.EmlakDetails;
import tr.pazartr.service.Models.IkinciElDetails;
import tr.pazartr.service.Models.IlanTipi;
import tr.pazartr.service.Models.ListingDetails;
import tr.pazartr.service.Models.NewListing;
import tr.pazartr.service.Models.Photo;
import tr.pazartr.service.Models.VasitaDetails;
import tr.pazartr.ui.AddressFields;
import tr.pazartr.ui.AppContext;
import tr.pazartr.ui.Ui;

/**
 * Menu 3.1 "Yeni İlan Ekleme Sihirbazı" (Nuh, A8). Four steps:
 * 1 type + category, 2 common + type-specific fields, 3 address, 4 photos (order + showcase).
 * "Yayınla" saves everything in one transaction; the listing goes live immediately.
 */
public final class NewListingWizard extends JPanel {

    private static final Path PHOTO_DIR = Path.of(System.getProperty("user.home"), ".pazartr", "photos");

    private final AppContext ctx;
    private final CardLayout cards = new CardLayout();
    private final JPanel steps = new JPanel(cards);
    private int step;
    private final JLabel stepLabel = new JLabel();
    private final JButton back = Ui.button("◀ Geri", () -> go(-1));
    private final JButton next = Ui.button("İleri ▶", () -> go(+1));
    private final JButton publish = Ui.button("Yayınla", this::publish);

    // step 1
    private final JRadioButton rVasita = new JRadioButton("Vasıta", true);
    private final JRadioButton rEmlak = new JRadioButton("Emlak");
    private final JRadioButton rIkinci = new JRadioButton("İkinci El / Sıfır Alışveriş");
    private final DefaultListModel<Category> catModel = new DefaultListModel<>();
    private final JList<Category> catList = new JList<>(catModel);
    private List<Category> allCats = List.of();

    // step 2 common
    private final JTextField baslik = new JTextField(30);
    private final JTextArea aciklama = new JTextArea(5, 30);
    private final JTextField fiyat = new JTextField(12);
    private final CardLayout typeCards = new CardLayout();
    private final JPanel typePanel = new JPanel(typeCards);
    // vasita
    private final JTextField marka = new JTextField(14);
    private final JTextField model = new JTextField(14);
    private final JTextField modelYili = new JTextField(6);
    private final JTextField km = new JTextField(10);
    private final JComboBox<String> yakit = new JComboBox<>(new String[] {"Benzin", "Dizel", "LPG", "Hibrit", "Elektrik"});
    private final JComboBox<String> vites = new JComboBox<>(new String[] {"Manuel", "Otomatik", "Yarı Otomatik"});
    private final JComboBox<String> kasa = new JComboBox<>(new String[] {"Sedan", "Hatchback", "Station Wagon", "SUV", "Pickup", "Coupe", "Cabrio", "Minivan", "Motosiklet", "Panelvan"});
    private final JTextField motor = new JTextField(6);
    private final JTextField hasar = new JTextField("0", 10);
    // emlak
    private final JComboBox<String> islem = new JComboBox<>(new String[] {"Satilik", "Kiralik"});
    private final JTextField m2 = new JTextField(6);
    private final JComboBox<String> oda = new JComboBox<>(new String[] {"1+0", "1+1", "2+1", "3+1", "3+2", "4+1", "4+2", "5+1", "6+"});
    private final JTextField binaYasi = new JTextField(4);
    private final JTextField kat = new JTextField(8);
    private final JComboBox<String> isitma = new JComboBox<>(new String[] {"Kombi", "Merkezi", "Yerden Isıtma", "Klima", "Soba", "Yok"});
    private final JTextField aidat = new JTextField(8);
    // ikinci el
    private final JComboBox<String> urunDurumu = new JComboBox<>(new String[] {"IkinciEl", "Sifir"});
    private final JCheckBox garanti = new JCheckBox("Garantisi var");
    private final JTextField desi = new JTextField("1", 5);
    private final JCheckBox paramGuvende = new JCheckBox("Param Güvende ile satışa açık", true);

    // step 3
    private final JCheckBox ownAddress = new JCheckBox("Kayıtlı adresimi kullan", true);
    private final AddressFields adres;

    // step 4
    private final DefaultListModel<File> photos = new DefaultListModel<>();
    private final JList<File> photoList = new JList<>(photos);
    private int vitrinIndex;

    public NewListingWizard(AppContext ctx) {
        super(new BorderLayout());
        this.ctx = ctx;
        adres = new AddressFields(ctx.addresses, false);

        steps.add(step1(), "0");
        steps.add(step2(), "1");
        steps.add(step3(), "2");
        steps.add(step4(), "3");

        add(Ui.title("Yeni İlan Ekleme Sihirbazı"), BorderLayout.NORTH);
        add(steps, BorderLayout.CENTER);
        add(Ui.row(stepLabel, back, next, publish), BorderLayout.SOUTH);
        go(0);
        Ui.attempt(this, this::loadCategories);
    }

    // ---------------- steps ----------------

    private JPanel step1() {
        ButtonGroup g = new ButtonGroup();
        for (JRadioButton r : new JRadioButton[] {rVasita, rEmlak, rIkinci}) {
            g.add(r);
            r.addActionListener(e -> filterCategories());
        }
        catList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        catList.setVisibleRowCount(14);
        JPanel p = new JPanel(new BorderLayout());
        p.add(Ui.row(new JLabel("1) İlan tipi:"), rVasita, rEmlak, rIkinci), BorderLayout.NORTH);
        JPanel c = new JPanel(new BorderLayout());
        c.add(new JLabel("  Kategori (en alt kategoriyi seçin):"), BorderLayout.NORTH);
        c.add(new JScrollPane(catList), BorderLayout.CENTER);
        p.add(c, BorderLayout.CENTER);
        return p;
    }

    private JPanel step2() {
        aciklama.setLineWrap(true);
        aciklama.setWrapStyleWord(true);
        Ui.Form common = new Ui.Form().add("Başlık:", baslik).add("Açıklama:", new JScrollPane(aciklama))
                .add("Fiyat (TL):", fiyat);
        typePanel.add(new Ui.Form().add("Marka:", marka).add("Model:", model).add("Model yılı:", modelYili)
                .add("Kilometre:", km).add("Yakıt:", yakit).add("Vites:", vites).add("Kasa tipi:", kasa)
                .add("Motor hacmi (cc, ops.):", motor).add("Hasar kaydı (TL):", hasar), IlanTipi.Vasita.name());
        typePanel.add(new Ui.Form().add("İşlem tipi:", islem).add("Net m²:", m2).add("Oda sayısı:", oda)
                .add("Bina yaşı:", binaYasi).add("Bulunduğu kat:", kat).add("Isıtma:", isitma)
                .add("Aidat (TL, ops.):", aidat), IlanTipi.Emlak.name());
        typePanel.add(new Ui.Form().add("Ürün durumu:", urunDurumu).add("", garanti).add("Kargo desi:", desi)
                .add("", paramGuvende), IlanTipi.IkinciEl.name());
        JPanel p = new JPanel(new BorderLayout());
        p.add(new JLabel("  2) İlan bilgileri ve türe özgü özellikler"), BorderLayout.NORTH);
        JPanel two = new JPanel(new java.awt.GridLayout(1, 2));
        two.add(common);
        two.add(typePanel);
        p.add(two, BorderLayout.CENTER);
        return p;
    }

    private JPanel step3() {
        Ui.Form f = new Ui.Form();
        f.full(ownAddress);
        adres.addTo(f, true);
        Runnable toggle = () -> {
            boolean on = !ownAddress.isSelected();
            adres.il.setEnabled(on);
            adres.ilce.setEnabled(on);
            adres.mahalle.setEnabled(on);
            adres.acikAdres.setEnabled(on);
        };
        ownAddress.addActionListener(e -> toggle.run());
        toggle.run();
        JPanel p = new JPanel(new BorderLayout());
        p.add(new JLabel("  3) İlanın adresi"), BorderLayout.NORTH);
        p.add(f, BorderLayout.CENTER);
        return p;
    }

    private JPanel step4() {
        photoList.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                return super.getListCellRendererComponent(l, (i + 1) + ". " + ((File) v).getName()
                        + (i == vitrinIndex ? "   ★ vitrin" : ""), i, s, f);
            }
        });
        JPanel p = new JPanel(new BorderLayout());
        p.add(new JLabel("  4) Fotoğraflar (sıra = gösterim sırası, ★ = vitrin fotoğrafı)"), BorderLayout.NORTH);
        p.add(new JScrollPane(photoList), BorderLayout.CENTER);
        p.add(Ui.row(Ui.button("Fotoğraf Ekle...", this::addPhotos), Ui.button("Yukarı", () -> move(-1)),
                Ui.button("Aşağı", () -> move(1)), Ui.button("Vitrin Yap", () -> {
                    if (photoList.getSelectedIndex() >= 0) vitrinIndex = photoList.getSelectedIndex();
                    photoList.repaint();
                }), Ui.button("Kaldır", () -> {
                    int i = photoList.getSelectedIndex();
                    if (i >= 0) photos.remove(i);
                    if (vitrinIndex >= photos.size()) vitrinIndex = 0;
                })), BorderLayout.SOUTH);
        return p;
    }

    // ---------------- behaviour ----------------

    private void loadCategories() {
        allCats = ctx.categories.tree();
        filterCategories();
    }

    private IlanTipi tip() {
        return rVasita.isSelected() ? IlanTipi.Vasita : rEmlak.isSelected() ? IlanTipi.Emlak : IlanTipi.IkinciEl;
    }

    private void filterCategories() {
        catModel.clear();
        for (Category c : allCats) if (c.rootId() == tip().rootKategoriId && c.parentId() != null) catModel.addElement(c);
        typeCards.show(typePanel, tip().name());
    }

    private void go(int delta) {
        if (delta > 0 && step == 0 && catList.getSelectedValue() == null) {
            Ui.error(this, "Bir kategori seçin.");
            return;
        }
        step = Math.max(0, Math.min(3, step + delta));
        cards.show(steps, String.valueOf(step));
        stepLabel.setText("Adım " + (step + 1) + " / 4   ");
        back.setEnabled(step > 0);
        next.setEnabled(step < 3);
        publish.setEnabled(step == 3);
    }

    private void addPhotos() {
        JFileChooser fc = new JFileChooser();
        fc.setMultiSelectionEnabled(true);
        fc.setFileFilter(new FileNameExtensionFilter("Resimler", "jpg", "jpeg", "png", "webp"));
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            for (File f : fc.getSelectedFiles()) photos.addElement(f);
        }
    }

    private void move(int d) {
        int i = photoList.getSelectedIndex();
        int j = i + d;
        if (i < 0 || j < 0 || j >= photos.size()) return;
        File f = photos.remove(i);
        photos.add(j, f);
        if (vitrinIndex == i) vitrinIndex = j;
        else if (vitrinIndex == j) vitrinIndex = i;
        photoList.setSelectedIndex(j);
    }

    private ListingDetails details() {
        return switch (tip()) {
            case Vasita -> new VasitaDetails(marka.getText().strip(), model.getText().strip(),
                    req(modelYili, "Model yılı"), req(km, "Kilometre"), (String) yakit.getSelectedItem(),
                    (String) vites.getSelectedItem(), (String) kasa.getSelectedItem(), Ui.parseIntOrNull(motor.getText()),
                    hasar.getText().isBlank() ? BigDecimal.ZERO : Ui.parseMoney(hasar.getText()));
            case Emlak -> new EmlakDetails((String) islem.getSelectedItem(), req(m2, "Net m²"),
                    (String) oda.getSelectedItem(), req(binaYasi, "Bina yaşı"), kat.getText().isBlank() ? "Giriş" : kat.getText().strip(),
                    (String) isitma.getSelectedItem(), aidat.getText().isBlank() ? null : Ui.parseMoney(aidat.getText()));
            case IkinciEl -> new IkinciElDetails((String) urunDurumu.getSelectedItem(), garanti.isSelected(),
                    Ui.parseMoney(desi.getText()), paramGuvende.isSelected());
        };
    }

    private static int req(JTextField f, String name) {
        Integer v = Ui.parseIntOrNull(f.getText());
        if (v == null) throw new BusinessException(name + " zorunludur.");
        return v;
    }

    /** Copies chosen images under ~/.pazartr/photos and returns their file:// URLs in order. */
    private List<Photo> storePhotos() throws IOException {
        List<Photo> out = new ArrayList<>();
        Files.createDirectories(PHOTO_DIR);
        for (int i = 0; i < photos.size(); i++) {
            File f = photos.get(i);
            String ext = f.getName().contains(".") ? f.getName().substring(f.getName().lastIndexOf('.')) : "";
            Path target = PHOTO_DIR.resolve(UUID.randomUUID() + ext);
            Files.copy(f.toPath(), target, StandardCopyOption.REPLACE_EXISTING);
            out.add(new Photo(target.toUri().toString(), i == vitrinIndex));
        }
        return out;
    }

    private void publish() {
        Ui.attempt(this, () -> {
            Category cat = catList.getSelectedValue();
            if (cat == null) throw new BusinessException("Kategori seçilmedi (adım 1).");
            Address a = ownAddress.isSelected() ? null : adres.value();
            NewListing l = new NewListing(tip(), cat.id(), baslik.getText(), aciklama.getText(),
                    Ui.parseMoney(fiyat.getText()), a, details(), List.of());
            List<Photo> stored = storePhotos();
            int id = ctx.listings.create(ctx.userId(), new NewListing(l.tip(), l.kategoriId(), l.baslik(), l.aciklama(),
                    l.fiyat(), l.address(), l.details(), stored));
            Ui.info(this, "İlan #" + id + " yayına alındı.");
            reset();
        });
    }

    private void reset() {
        for (JTextField f : new JTextField[] {baslik, fiyat, marka, model, modelYili, km, motor, m2, binaYasi, kat, aidat}) {
            f.setText("");
        }
        aciklama.setText("");
        hasar.setText("0");
        desi.setText("1");
        photos.clear();
        vitrinIndex = 0;
        step = 0;
        go(0);
    }
}
