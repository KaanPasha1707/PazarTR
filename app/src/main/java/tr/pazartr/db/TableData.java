package tr.pazartr.db;

import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** A detached result set: column labels + rows. Shown directly in Swing JTables. */
public record TableData(List<String> columns, List<Object[]> rows) {

    public static TableData from(ResultSet rs) throws SQLException {
        ResultSetMetaData md = rs.getMetaData();
        int n = md.getColumnCount();
        List<String> cols = new ArrayList<>(n);
        for (int i = 1; i <= n; i++) cols.add(md.getColumnLabel(i));
        List<Object[]> rows = new ArrayList<>();
        while (rs.next()) {
            Object[] r = new Object[n];
            for (int i = 1; i <= n; i++) {
                Object v = rs.getObject(i);
                // PGobject (enums) -> plain String for display/comparison
                r[i - 1] = (v instanceof org.postgresql.util.PGobject pg) ? pg.getValue() : v;
            }
            rows.add(r);
        }
        return new TableData(cols, rows);
    }

    public int size() {
        return rows.size();
    }

    public boolean isEmpty() {
        return rows.isEmpty();
    }

    public Object get(int row, String column) {
        int idx = columns.indexOf(column);
        if (idx < 0) throw new IllegalArgumentException("No column " + column + " in " + columns);
        return rows.get(row)[idx];
    }

    /** First row as a single value (for scalar queries). */
    public Object scalar() {
        return rows.isEmpty() ? null : rows.get(0)[0];
    }
}
