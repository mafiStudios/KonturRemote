package local.kontur.diagnostics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Local display pagination only; does not parse or change diagnostic data. */
final class ReportPages {
    private ReportPages() {}

    static List<String> wrap(List<String> lines, int width) {
        if (width < 2) throw new IllegalArgumentException("Invalid display width");
        List<String> visible = new ArrayList<>();
        for (String line : lines) {
            if (line.length() <= width) {
                visible.add(line);
                continue;
            }
            for (int start = 0; start < line.length();) {
                int end = Math.min(start + width, line.length());
                if (end < line.length() && Character.isHighSurrogate(line.charAt(end - 1))
                        && Character.isLowSurrogate(line.charAt(end))) end--;
                visible.add(line.substring(start, end));
                start = end;
            }
        }
        return Collections.unmodifiableList(visible);
    }

    static int count(int size, int rows) {
        int safeRows = Math.max(1, rows);
        return size <= 0 ? 1 : 1 + (size - 1) / safeRows;
    }

    static int clampPage(int requested, int size, int rows) {
        return Math.max(0, Math.min(requested, count(size, rows) - 1));
    }

    static List<String> slice(List<String> visible, int requested, int rows) {
        int safeRows = Math.max(1, rows);
        int page = clampPage(requested, visible.size(), safeRows);
        int start = page * safeRows;
        return visible.subList(start, start + Math.min(safeRows, visible.size() - start));
    }
}
