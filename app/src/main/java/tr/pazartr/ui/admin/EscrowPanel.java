package tr.pazartr.ui.admin;

import java.awt.BorderLayout;

import javax.swing.JLabel;
import javax.swing.JScrollPane;

import tr.pazartr.ui.AppContext;
import tr.pazartr.ui.DataTable;
import tr.pazartr.ui.Refreshable;
import tr.pazartr.ui.Ui;

/** Admin 4.2: blocked amounts by blocking time, refund to buyer (Tx). (Nuh, A11) */
public final class EscrowPanel extends Refreshable {

    private final AppContext ctx;
    private final DataTable table = new DataTable();
    private final JLabel total = new JLabel();

    public EscrowPanel(AppContext ctx) {
        super(new BorderLayout());
        this.ctx = ctx;
        add(Ui.row(Ui.title("Finansal Havuz (Escrow)"), total), BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);
        add(Ui.row(Ui.button("Alıcıya İade Et", this::refund), Ui.button("Yenile", () -> Ui.attempt(this, this::refresh)),
                new JLabel("  En uzun süredir bloke bekleyen siparişler en üstte.")), BorderLayout.SOUTH);
    }

    private void refund() {
        Integer id = table.selectedId();
        if (id == null) {
            Ui.error(this, "Önce bir sipariş seçin.");
            return;
        }
        if (!Ui.confirm(this, "Sipariş #" + id + " iptal edilip " + Ui.money(table.selected("Bloke Tutar"))
                + " alıcıya iade edilsin mi?\nİlan yeniden yayına alınacak.")) return;
        Ui.attempt(this, () -> {
            ctx.orders.refund(id);
            Ui.info(this, "İade tamamlandı.");
            refresh();
        });
    }

    @Override
    public void refresh() {
        table.setData(ctx.orders.pendingEscrow());
        total.setText("Toplam bloke: " + Ui.money(ctx.orders.totalBlocked()) + " · " + table.data().size() + " sipariş");
    }
}
