package tr.pazartr.ui;

import java.awt.event.HierarchyEvent;

import javax.swing.JPanel;

/** Panel that reloads its data every time its tab becomes visible. */
public abstract class Refreshable extends JPanel {

    protected Refreshable(java.awt.LayoutManager layout) {
        super(layout);
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing()) {
                Ui.attempt(this, this::refresh);
            }
        });
    }

    public abstract void refresh();
}
