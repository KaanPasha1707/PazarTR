package tr.pazartr.ui;

import java.util.List;

import javax.swing.JComboBox;
import javax.swing.JTextField;

import tr.pazartr.service.AddressCatalog;
import tr.pazartr.service.Models.Address;

/**
 * İl / İlçe / Mahalle cascading combo boxes filled from {@link AddressCatalog} (PTT list) +
 * free-text "açık adres". If the catalog is empty the combos become editable.
 */
public final class AddressFields {

    public final JComboBox<String> il = new JComboBox<>();
    public final JComboBox<String> ilce = new JComboBox<>();
    public final JComboBox<String> mahalle = new JComboBox<>();
    public final JTextField acikAdres = new JTextField(28);
    private final AddressCatalog catalog;
    private final boolean allowBlank;

    /** @param allowBlank adds an empty first entry (for search filters) */
    public AddressFields(AddressCatalog catalog, boolean allowBlank) {
        this.catalog = catalog;
        this.allowBlank = allowBlank;
        boolean free = catalog.isEmpty();
        il.setEditable(free);
        ilce.setEditable(free);
        mahalle.setEditable(free);
        fill(il, catalog.iller());
        il.addActionListener(e -> fill(ilce, catalog.ilceler(str(il))));
        ilce.addActionListener(e -> fill(mahalle, catalog.mahalleler(str(il), str(ilce))));
        fill(ilce, catalog.ilceler(str(il)));
    }

    private void fill(JComboBox<String> box, List<String> items) {
        box.removeAllItems();
        if (allowBlank) box.addItem("");
        items.forEach(box::addItem);
    }

    private static String str(JComboBox<String> b) {
        Object v = b.isEditable() ? b.getEditor().getItem() : b.getSelectedItem();
        return v == null ? "" : v.toString().strip();
    }

    public String il() {
        return str(il);
    }

    public String ilce() {
        return str(ilce);
    }

    public String mahalle() {
        return str(mahalle);
    }

    public Address value() {
        return new Address(il(), ilce(), mahalle(), acikAdres.getText());
    }

    public void set(Address a) {
        il.setSelectedItem(a.il());
        ilce.setSelectedItem(a.ilce());
        mahalle.setSelectedItem(a.mahalle());
        acikAdres.setText(a.acikAdres());
    }

    public Ui.Form addTo(Ui.Form f, boolean withAcikAdres) {
        f.add("İl:", il).add("İlçe:", ilce).add("Mahalle:", mahalle);
        if (withAcikAdres) f.add("Açık adres:", acikAdres);
        return f;
    }

    public AddressCatalog catalog() {
        return catalog;
    }
}
