package tr.pazartr.ui.seller;

import java.awt.BorderLayout;

import javax.swing.JComboBox;
import javax.swing.JOptionPane;
import javax.swing.JScrollPane;
import javax.swing.JTextField;

import tr.pazartr.ui.AppContext;
import tr.pazartr.ui.DataTable;
import tr.pazartr.ui.Refreshable;
import tr.pazartr.ui.Ui;

/** Menu 3.3: incoming orders, cargo entry (Tx), cargo status update. (Nuh, A10) */
public final class IncomingOrdersPanel extends Refreshable {

    private static final String[] FIRMS = {"Yurtiçi Kargo", "Aras Kargo", "MNG Kargo", "PTT Kargo", "Sürat Kargo", "HepsiJet"};

    private final AppContext ctx;
    private final DataTable table = new DataTable();

    public IncomingOrdersPanel(AppContext ctx) {
        super(new BorderLayout());
        this.ctx = ctx;
        add(Ui.title("Gelen Siparişler"), BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);
        add(Ui.row(Ui.button("Kargoya Ver", this::ship), Ui.button("Kargo Durumunu Güncelle", this::cargoStatus),
                Ui.button("Yenile", () -> Ui.attempt(this, this::refresh))), BorderLayout.SOUTH);
    }

    private void ship() {
        Integer id = table.selectedId();
        if (id == null) {
            Ui.error(this, "Önce bir sipariş seçin.");
            return;
        }
        JComboBox<String> firm = new JComboBox<>(FIRMS);
        firm.setEditable(true);
        JTextField code = new JTextField(18);
        Ui.Form f = new Ui.Form().add("Kargo firması:", firm).add("Takip kodu:", code);
        if (JOptionPane.showConfirmDialog(this, f, "Sipariş #" + id + " kargoya ver",
                JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        Ui.attempt(this, () -> {
            ctx.orders.ship(ctx.userId(), id, String.valueOf(firm.getEditor().getItem()), code.getText());
            Ui.info(this, "Kargo kaydı oluşturuldu, sipariş 'Kargolandi' durumuna geçti.");
            refresh();
        });
    }

    private void cargoStatus() {
        Integer id = table.selectedId();
        if (id == null) {
            Ui.error(this, "Önce bir sipariş seçin.");
            return;
        }
        Object s = JOptionPane.showInputDialog(this, "Yeni kargo durumu:", "Sipariş #" + id,
                JOptionPane.QUESTION_MESSAGE, null, new String[] {"DagitimaCikti", "TeslimEdildi"}, "DagitimaCikti");
        if (s == null) return;
        Ui.attempt(this, () -> {
            ctx.orders.updateCargoStatus(ctx.userId(), id, (String) s);
            refresh();
        });
    }

    @Override
    public void refresh() {
        table.setData(ctx.orders.incomingOrders(ctx.userId()));
    }
}
