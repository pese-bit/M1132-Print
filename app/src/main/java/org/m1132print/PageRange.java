package org.m1132print;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Parses page selections such as "1-3,5,8-" (1-based). Empty text or "все"/"all" selects every page. */
final class PageRange {
    private PageRange() {}

    /** @return 0-based page indices in the order given; throws IllegalArgumentException with a readable message */
    static int[] parse(String text, int total) {
        if (total < 1) throw new IllegalArgumentException(AppText.t(
                "В документе нет страниц", "The document has no pages"));
        String s = text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
        List<Integer> out = new ArrayList<>();
        // "все" is the Russian word for "all", escaped so the source encoding can't matter
        if (s.isEmpty() || s.equals("все") || s.equals("all") || s.equals("*")) {
            for (int i = 0; i < total; i++) out.add(i);
        } else {
            for (String part : s.split("[,;\\s]+")) {
                if (part.isEmpty()) continue;
                int dash = part.indexOf('-');
                int from;
                int to;
                try {
                    if (dash < 0) {
                        from = to = Integer.parseInt(part);
                    } else {
                        String a = part.substring(0, dash);
                        String b = part.substring(dash + 1);
                        from = a.isEmpty() ? 1 : Integer.parseInt(a);
                        to = b.isEmpty() ? total : Integer.parseInt(b);
                    }
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException(AppText.fmt(
                            "Не понял диапазон: \"%s\"", "Cannot understand the page range: “%s”", part));
                }
                if (from < 1 || to > total || from > to) {
                    throw new IllegalArgumentException(AppText.fmt(
                            "Страницы \"%s\" вне диапазона 1..%d",
                            "Pages “%s” are outside the range 1..%d", part, total));
                }
                for (int i = from; i <= to; i++) out.add(i - 1);
            }
        }
        if (out.isEmpty()) throw new IllegalArgumentException(AppText.t(
                "Не выбрано ни одной страницы", "No pages selected"));
        int[] r = new int[out.size()];
        for (int i = 0; i < r.length; i++) r[i] = out.get(i);
        return r;
    }
}
