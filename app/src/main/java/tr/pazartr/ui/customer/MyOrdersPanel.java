package tr.pazartr.ui.customer;

import java.awt.BorderLayout;

import javax.swing.JLabel;
import javax.swing.JScrollPane;

import tr.pazartr.ui.AppContext;
import tr.pazartr.ui.DataTable;
import tr.pazartr.ui.Refreshable;
import tr.pazartr.ui.Ui;

/** Menu 2.3: my orders + cargo tracking + "Onayla" (escrow release, Tx). (Nuh, A7) */
public final class MyOrdersPanel extends Refreshable {

    private final AppContext ctx;
    private final DataTable table = new DataTable();

    public MyOrdersPanel(AppContext ctx) {
        super(new BorderLayout());
        this.ctx = ctx;
        add(Ui.title("Siparişlerim ve Kargo Takibi"), BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);
        add(Ui.row(
                Ui.button("Teslim Aldım - Onayla", this::confirm),
                Ui.button("Yenile", () -> Ui.attempt(this, this::refresh)),
                new JLabel("  Onay verdiğinizde havuzdaki tutar satıcıya aktarılır.")), BorderLayout.SOUTH);
    }

    private void confirm() {
        Integer id = table.selectedId();
        if (id == null) {
            Ui.error(this, "Önce bir sipariş seçin.");
            return;
        }
        if (!Ui.confirm(this, "Ürünü teslim aldığınızı onaylıyor musunuz?\n"
                + Ui.money(table.selected("Tutar")) + " satıcıya aktarılacak. Bu işlem geri alınamaz.")) return;
        Ui.attempt(this, () -> {
            ctx.orders.confirmDelivery(ctx.userId(), id);
            Ui.info(this, "Sipariş tamamlandı, ödeme satıcıya aktarıldı.");
            refresh();
        });
    }

    @Override
    public void refresh() {
        table.setData(ctx.orders.myOrders(ctx.userId()));
    }
}
