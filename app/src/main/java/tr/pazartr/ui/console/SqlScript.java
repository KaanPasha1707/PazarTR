package tr.pazartr.ui.console;

import java.util.ArrayList;
import java.util.List;

/**
 * Splits console text into units the way psql does: SQL statements end with {@code ;},
 * a statement may end with {@code \gset} instead (store the first row in variables), and a line
 * that starts with a backslash is a meta command ({@code \dt}, {@code \d ilan}, …).
 * Quotes, dollar quotes ({@code $$ … $$}) and comments are respected, so trigger bodies split correctly.
 */
public final class SqlScript {

    public enum Kind { SQL, META }

    /** One thing to run. {@code gset} = store the result's first row as variables. */
    public record Unit(Kind kind, String text, boolean gset) {
    }

    private SqlScript() {
    }

    public static List<Unit> parse(String script) {
        List<Unit> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        String s = script.replace("\r\n", "\n");
        int n = s.length();
        int i = 0;
        boolean lineStart = true;
        while (i < n) {
            char c = s.charAt(i);
            // meta command: backslash as the first non-blank character of a line, outside a statement
            if (lineStart && c == '\\' && cur.toString().isBlank()) {
                int end = s.indexOf('\n', i);
                if (end < 0) end = n;
                out.add(new Unit(Kind.META, s.substring(i, end).strip(), false));
                cur.setLength(0);
                i = end;
                continue;
            }
            if (c == '\n') {
                lineStart = true;
                cur.append(c);
                i++;
                continue;
            }
            if (!Character.isWhitespace(c)) lineStart = false;

            if (c == '-' && i + 1 < n && s.charAt(i + 1) == '-') {            // -- comment
                int end = s.indexOf('\n', i);
                if (end < 0) end = n;
                cur.append(s, i, end);
                i = end;
            } else if (c == '/' && i + 1 < n && s.charAt(i + 1) == '*') {     // /* comment */
                int end = s.indexOf("*/", i + 2);
                end = end < 0 ? n : end + 2;
                cur.append(s, i, end);
                i = end;
            } else if (c == '\'' || c == '"') {                               // 'text' or "ident"
                int j = i + 1;
                while (j < n) {
                    if (s.charAt(j) == c) {
                        if (j + 1 < n && s.charAt(j + 1) == c) { j += 2; continue; }
                        break;
                    }
                    j++;
                }
                int end = Math.min(n, j + 1);
                cur.append(s, i, end);
                i = end;
            } else if (c == '$' && dollarTag(s, i) != null) {                 // $$ body $$ / $tag$ … $tag$
                String tag = dollarTag(s, i);
                int end = s.indexOf(tag, i + tag.length());
                end = end < 0 ? n : end + tag.length();
                cur.append(s, i, end);
                i = end;
            } else if (c == '\\' && s.startsWith("\\gset", i)) {               // … \gset
                flush(out, cur, true);
                i += 5;
            } else if (c == ';') {
                cur.append(c);
                flush(out, cur, false);
                i++;
            } else {
                cur.append(c);
                i++;
            }
        }
        flush(out, cur, false);
        return out;
    }

    private static void flush(List<Unit> out, StringBuilder cur, boolean gset) {
        String t = cur.toString().strip();
        cur.setLength(0);
        if (onlyComments(t)) return;
        if (t.endsWith(";")) t = t.substring(0, t.length() - 1).strip();
        if (!t.isEmpty()) out.add(new Unit(Kind.SQL, t, gset));
    }

    private static boolean onlyComments(String t) {
        for (String line : t.split("\n")) {
            String l = line.strip();
            if (!l.isEmpty() && !l.startsWith("--") && !l.equals(";")) return false;
        }
        return true;
    }

    /** "$$" or "$tag$" starting at i, or null. */
    private static String dollarTag(String s, int i) {
        int j = i + 1;
        while (j < s.length() && (Character.isLetterOrDigit(s.charAt(j)) || s.charAt(j) == '_')) j++;
        if (j < s.length() && s.charAt(j) == '$') {
            String tag = s.substring(i, j + 1);
            // "$1" is a parameter, not a tag
            if (tag.length() > 2 && Character.isDigit(tag.charAt(1))) return null;
            return tag;
        }
        return null;
    }
}
