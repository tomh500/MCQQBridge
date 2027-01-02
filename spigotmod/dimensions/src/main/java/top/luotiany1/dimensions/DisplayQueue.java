package top.luotiany1.dimensions;

import java.util.LinkedHashSet;

final class DisplayQueue<T> {
    private final LinkedHashSet<T> entries = new LinkedHashSet<>();

    void add(T entry) { entries.add(entry); }

    T peek() { return entries.isEmpty() ? null : entries.getFirst(); }

    T remove() { return entries.removeFirst(); }

    void remove(T entry) { entries.remove(entry); }

    boolean isEmpty() { return entries.isEmpty(); }

    int size() { return entries.size(); }

    void clear() { entries.clear(); }
}
