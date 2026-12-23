package local.kontur.diagnostics;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class ReportPagesTest {
    public static void main(String[] args) {
        if (ReportPages.count(0, 0) != 1 || !ReportPages.slice(new ArrayList<>(), 9, 0).isEmpty())
            throw new AssertionError("Empty report");
        String text = "Я".repeat(51) + "🎛" + "П".repeat(70);
        List<String> wrapped = ReportPages.wrap(Arrays.asList(text, "", "конец"), 52);
        if (!String.join("", wrapped).equals(text + "конец") || !wrapped.contains(""))
            throw new AssertionError("Display lost characters");
        for (String segment : wrapped)
            if (segment.length() > 52 || (!segment.isEmpty() && Character.isHighSurrogate(segment.charAt(segment.length()-1))))
                throw new AssertionError("Invalid line wrap");
        List<String> large = new ArrayList<>();
        for (int i = 0; i < 50000; i++) large.add("Строка " + i);
        List<String> prepared = ReportPages.wrap(large, 52);
        for (int rows : new int[]{0, 1, 7, 48, 99999}) {
            if (!ReportPages.slice(prepared, -5, rows).get(0).equals(large.get(0)))
                throw new AssertionError("First page");
            List<String> last = ReportPages.slice(prepared, Integer.MAX_VALUE, rows);
            if (!last.get(last.size()-1).equals(large.get(large.size()-1)))
                throw new AssertionError("Last page");
        }
        System.out.println("Report pagination: empty, Unicode, 50000 lines, page boundaries OK.");
    }
}
