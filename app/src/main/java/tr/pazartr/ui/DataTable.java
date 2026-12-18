package tr.pazartr.ui;

import java.awt.Component;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.function.IntConsumer;

import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

import tr.pazartr.db.TableData;

/** Read-only, sortable JTable fed by {@link TableData}; first column is usually the record id. */
public final class DataTable extends JTable {

    private TableData data = new TableData(java.util.List.of(), java.util.List.of());

    private final AbstractTableModel model = new AbstractTableModel() {
        @Override
        public int getRowCount() {
            return data.size();
        }

        @Override
        public int getColumnCount() {
            return data.columns().size();
        }

        @Override
        public String getColumnName(int c) {
            return data.columns().get(c);
        }

        @Override
        public Object getValueAt(int r, int c) {
            return data.rows().get(r)[c];
        }

        @Override
        public Class<?> getColumnClass(int c) {
            for (Object[] r : data.rows()) {
                if (r[c] != null) return r[c].getClass();
            }
            return Object.class;
        }
    };

    public DataTable() {
        setModel(model);
        setAutoCreateRowSorter(true);
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        setFillsViewportHeight(true);
        setRowHeight(22);
        DefaultTableCellRenderer r = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int row, int col) {
                super.getTableCellRendererComponent(t, Ui.format(v), s, f, row, col);
                setHorizontalAlignment(v instanceof Number ? SwingConstants.RIGHT : SwingConstants.LEFT);
                return this;
            }
        };
        setDefaultRenderer(Object.class, r);
        setDefaultRenderer(Number.class, r);
        setDefaultRenderer(BigDecimal.class, r);
        setDefaultRenderer(Integer.class, r);
        setDefaultRenderer(Long.class, r);
        setDefaultRenderer(Boolean.class, r);
        setDefaultRenderer(OffsetDateTime.class, r);
    }

    public void setData(TableData d) {
        this.data = d;
        model.fireTableStructureChanged();
    }

    public TableData data() {
        return data;
    }

    /** Value of the given column in the selected row (view -> model index conversion included). */
    public Object selected(int column) {
        int v = getSelectedRow();
        if (v < 0) return null;
        return data.rows().get(convertRowIndexToModel(v))[column];
    }

    public Object selected(String column) {
        int idx = data.columns().indexOf(column);
        return idx < 0 ? null : selected(idx);
    }

    /** Id (first column) of the selected row or null. */
    public Integer selectedId() {
        Object v = selected(0);
        return v == null ? null : ((Number) v).intValue();
    }

    public void onDoubleClick(IntConsumer idHandler) {
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && selectedId() != null) idHandler.accept(selectedId());
            }
        });
    }
}
