package tr.pazartr.ui.admin;

import java.awt.BorderLayout;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.swing.BorderFactory;
import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;

import tr.pazartr.service.Models.Category;
import tr.pazartr.ui.AppContext;
import tr.pazartr.ui.DataTable;
import tr.pazartr.ui.Refreshable;
import tr.pazartr.ui.Ui;
import tr.pazartr.ui.customer.ListingDetailDialog;

/** Admin 4.1: take down listings that break the rules, define new main/sub categories. (Nuh, A11) */
public final class ModerationPanel extends Refreshable {

    private final AppContext ctx;
    private final DataTable table = new DataTable();
    private final JTextField text = new JTextField(20);
    private final JComboBox<String> durum = new JComboBox<>(new String[] {"", "Yayinda", "Satildi", "Pasif"});
    private final JTree tree = new JTree(new DefaultMutableTreeNode("Kategoriler"));
    private final JTextField catName = new JTextField(16);

    public ModerationPanel(AppContext ctx) {
        super(new BorderLayout());
        this.ctx = ctx;

        JPanel left = new JPanel(new BorderLayout());
        left.add(Ui.row(Ui.title("İlan Denetimi"), text, durum,
                Ui.button("Ara", () -> Ui.attempt(this, this::loadListings))), BorderLayout.NORTH);
        left.add(new JScrollPane(table), BorderLayout.CENTER);
        left.add(Ui.row(Ui.button("Yayından Kaldır (Pasif)", this::takeDown),
                Ui.button("Detay", () -> {
                    Integer id = table.selectedId();
                    if (id != null) new ListingDetailDialog(this, ctx, id).setVisible(true);
                })), BorderLayout.SOUTH);
        text.addActionListener(e -> Ui.attempt(this, this::loadListings));

        JPanel right = new JPanel(new BorderLayout());
        right.setBorder(BorderFactory.createTitledBorder("Kategori Ağacı"));
        right.add(new JScrollPane(tree), BorderLayout.CENTER);
        Ui.Form f = new Ui.Form().add("Yeni kategori adı:", catName);
        f.full(Ui.row(Ui.button("Seçilenin Altına Ekle", () -> addCategory(false)),
                Ui.button("Ana Kategori Ekle", () -> addCategory(true))));
        right.add(f, BorderLayout.SOUTH);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
        split.setResizeWeight(0.72);
        add(split, BorderLayout.CENTER);
    }

    private void loadListings() {
        String d = (String) durum.getSelectedItem();
        table.setData(ctx.admin.listings(text.getText(), d == null || d.isEmpty() ? null : d, 500));
    }

    private void takeDown() {
        Integer id = table.selectedId();
        if (id == null) {
            Ui.error(this, "Önce bir ilan seçin.");
            return;
        }
        if (!Ui.confirm(this, "İlan #" + id + " kurallara aykırı olduğu için yayından kaldırılsın mı?")) return;
        if (Ui.attempt(this, () -> ctx.admin.takeDown(id))) Ui.attempt(this, this::loadListings);
    }

    private void addCategory(boolean root) {
        Integer parent = null;
        if (!root) {
            Object sel = tree.getLastSelectedPathComponent();
            if (!(sel instanceof DefaultMutableTreeNode n) || !(n.getUserObject() instanceof Category c)) {
                Ui.error(this, "Önce ağaçtan bir üst kategori seçin.");
                return;
            }
            parent = c.id();
        }
        Integer p = parent;
        if (Ui.attempt(this, () -> ctx.categories.add(p, catName.getText()))) {
            catName.setText("");
            Ui.attempt(this, this::loadTree);
        }
    }

    private void loadTree() {
        List<Category> cats = ctx.categories.tree();
        DefaultMutableTreeNode root = new DefaultMutableTreeNode("Kategoriler");
        Map<Integer, DefaultMutableTreeNode> nodes = new HashMap<>();
        for (Category c : cats) {              // depth-first order: parents come first
            DefaultMutableTreeNode n = new DefaultMutableTreeNode(c) {
                @Override
                public String toString() {
                    return c.name() + "  (#" + c.id() + ")";
                }
            };
            nodes.put(c.id(), n);
            (c.parentId() == null ? root : nodes.get(c.parentId())).add(n);
        }
        tree.setModel(new DefaultTreeModel(root));
        for (int i = 0; i < tree.getRowCount(); i++) tree.expandRow(i);
    }

    @Override
    public void refresh() {
        loadListings();
        loadTree();
    }
}
