package tr.pazartr.ui.common;

import java.awt.BorderLayout;

import javax.swing.JCheckBox;
import javax.swing.JScrollPane;

import tr.pazartr.ui.AppContext;
import tr.pazartr.ui.DataTable;
import tr.pazartr.ui.Refreshable;
import tr.pazartr.ui.Ui;
import tr.pazartr.ui.customer.ListingDetailDialog;

/** Common 1.3 Bildirimler (price change / sold / taken down on favourites). (Kaan, B6) */
public final class NotificationsPanel extends Refreshable {

    private final AppContext ctx;
    private final DataTable table = new DataTable();
    private final JCheckBox onlyUnread = new JCheckBox("Yalnızca okunmamış");

    public NotificationsPanel(AppContext ctx) {
        super(new BorderLayout());
        this.ctx = ctx;
        onlyUnread.addActionListener(e -> Ui.attempt(this, this::refresh));
        add(Ui.row(Ui.title("Bildirimler"), onlyUnread), BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);
        table.onDoubleClick(id -> {
            ctx.notifications.markRead(ctx.userId(), id);
            Object ilan = table.selected("İlan No");
            if (ilan != null) new ListingDetailDialog(this, ctx, ((Number) ilan).intValue()).setVisible(true);
            Ui.attempt(this, this::refresh);
        });
        add(Ui.row(Ui.button("Okundu İşaretle", () -> {
            Integer id = table.selectedId();
            if (id != null && Ui.attempt(this, () -> ctx.notifications.markRead(ctx.userId(), id))) Ui.attempt(this, this::refresh);
        }), Ui.button("Tümünü Okundu Yap", () -> {
            if (Ui.attempt(this, () -> ctx.notifications.markAllRead(ctx.userId()))) Ui.attempt(this, this::refresh);
        })), BorderLayout.SOUTH);
    }

    @Override
    public void refresh() {
        table.setData(ctx.notifications.list(ctx.userId(), onlyUnread.isSelected()));
    }
}
