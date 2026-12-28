package org.m1132print;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Order of printable pages across one or more documents. Each entry points at a page inside one source, so
 * moving or deleting a page never copies document data.
 *
 * Pure Java on purpose: the reordering rules are covered by host tests.
 */
final class PageOrder {
    static final class Entry {
        private final int source;
        private final int page;

        Entry(int source, int page) {
            if (source < 0 || page < 0) throw new IllegalArgumentException("Отрицательная ссылка на страницу");
            this.source = source;
            this.page = page;
        }

        int source() {
            return source;
        }

        int page() {
            return page;
        }
    }

    private final List<Entry> entries;

    PageOrder(List<Entry> entries) {
        if (entries == null || entries.isEmpty()) throw new IllegalArgumentException("Нет страниц");
        this.entries = new ArrayList<>(entries);
    }

    int size() {
        return entries.size();
    }

    Entry get(int index) {
        return entries.get(index);
    }

    List<Entry> entries() {
        return Collections.unmodifiableList(entries);
    }

    /** Moves the page at {@code from} to position {@code to}; both indices must be inside the order. */
    void move(int from, int to) {
        if (from < 0 || from >= entries.size()) {
            throw new IllegalArgumentException("Нет страницы " + (from + 1));
        }
        if (to < 0 || to >= entries.size()) {
            throw new IllegalArgumentException("Нет позиции " + (to + 1));
        }
        if (from == to) return;
        entries.add(to, entries.remove(from));
    }

    /** Removes a page; the last remaining page cannot be removed. */
    void remove(int index) {
        if (index < 0 || index >= entries.size()) {
            throw new IllegalArgumentException("Нет страницы " + (index + 1));
        }
        if (entries.size() == 1) {
            throw new IllegalArgumentException("Нельзя удалить единственную страницу");
        }
        entries.remove(index);
    }
}