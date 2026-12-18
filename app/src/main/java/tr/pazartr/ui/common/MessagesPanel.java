package tr.pazartr.ui.common;

import java.awt.BorderLayout;

import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextField;

import tr.pazartr.ui.AppContext;
import tr.pazartr.ui.DataTable;
import tr.pazartr.ui.Refreshable;
import tr.pazartr.ui.Ui;

/** Common 1.2 Mesajlar: conversations per listing, thread, reply, mark read. (Kaan, B6) */
public final class MessagesPanel extends Refreshable {

    private final AppContext ctx;
    private final DataTable conversations = new DataTable();
    private final DataTable thread = new DataTable();
    private final JTextField reply = new JTextField(40);

    public MessagesPanel(AppContext ctx) {
        super(new BorderLayout());
        this.ctx = ctx;
        conversations.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) Ui.attempt(this, this::openThread);
        });
        JPanel right = new JPanel(new BorderLayout());
        right.add(new JScrollPane(thread), BorderLayout.CENTER);
        right.add(Ui.row(reply, Ui.button("Yanıtla", this::send)), BorderLayout.SOUTH);
        reply.addActionListener(e -> send());

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(conversations), right);
        split.setResizeWeight(0.45);
        add(Ui.row(Ui.title("Mesajlar"), Ui.button("Yenile", () -> Ui.attempt(this, this::refresh))), BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
    }

    private Integer ilan() {
        Object v = conversations.selected("İlan No");
        return v == null ? null : ((Number) v).intValue();
    }

    private Integer other() {
        Object v = conversations.selected("Kişi No");
        return v == null ? null : ((Number) v).intValue();
    }

    private void openThread() {
        if (ilan() == null) return;
        ctx.messages.markThreadRead(ctx.userId(), ilan(), other());
        thread.setData(ctx.messages.thread(ctx.userId(), ilan(), other()));
    }

    private void send() {
        if (ilan() == null) {
            Ui.error(this, "Önce bir konuşma seçin.");
            return;
        }
        int i = ilan();
        int o = other();
        if (Ui.attempt(this, () -> ctx.messages.send(ctx.userId(), o, i, reply.getText()))) {
            reply.setText("");
            Ui.attempt(this, () -> thread.setData(ctx.messages.thread(ctx.userId(), i, o)));
        }
    }

    @Override
    public void refresh() {
        conversations.setData(ctx.messages.conversations(ctx.userId()));
        thread.setData(new tr.pazartr.db.TableData(java.util.List.of(), java.util.List.of()));
    }
}
