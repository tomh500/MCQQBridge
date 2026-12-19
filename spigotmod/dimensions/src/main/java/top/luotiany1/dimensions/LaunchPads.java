package top.luotiany1.dimensions;

import java.util.function.Predicate;

/** A member stores the offset back to its center, including across chunk borders. */
abstract class LaunchPads<T> {
    static final int SIZE = 9;
    Predicate<T> occupied = block -> false;

    abstract T relative(T block, int dx, int dz);
    abstract boolean loaded(T block);
    abstract boolean part(T block);
    abstract Byte link(T block);
    abstract void link(T block, Byte value);
    abstract void remove(T block);

    private T at(T block, int index) {
        return relative(block, index / 3 - 1, index % 3 - 1);
    }

    private T owner(T block) {
        Byte offset = link(block);
        return offset == null || offset < 0 || offset >= SIZE ? null : at(block, offset);
    }

    private boolean available(T center) {
        for (int i = 0; i < SIZE; i++) if (!loaded(at(center, i))) return false;
        return true;
    }

    private boolean complete(T center, T broken) {
        for (int i = 0; i < SIZE; i++) {
            T cell = at(center, i);
            if (!loaded(cell) || !center.equals(owner(cell)) || (!cell.equals(broken) && !part(cell))) return false;
        }
        return true;
    }

    T center(T block) {
        if (!loaded(block) || !part(block)) return null;
        T existing = owner(block);
        if (existing != null) {
            if (complete(existing, null)) return existing;
            if (!available(existing) || occupied.test(existing)) return null;
            // Repair a stale footprint after external block edits without claiming foreign blocks.
            for (int i = 0; i < SIZE; i++) {
                T cell = at(existing, i);
                if (existing.equals(owner(cell))) link(cell, null);
            }
        }
        for (int i = 0; i < SIZE; i++) {
            T center = at(block, i);
            if (!free(center) || reserved(center)) continue;
            for (int j = 0; j < SIZE; j++) link(at(center, j), (byte) (8 - j));
            return center;
        }
        return null;
    }

    private boolean free(T center) {
        for (int i = 0; i < SIZE; i++) {
            T cell = at(center, i);
            if (!loaded(cell) || !part(cell) || owner(cell) != null) return false;
        }
        return true;
    }

    // Legacy pads had no links. Reserve the footprint of an already deployed rocket first.
    private boolean reserved(T center) {
        if (occupied.test(center)) return false;
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) {
            if (x == 0 && z == 0) continue;
            T other = relative(center, x, z);
            if (loaded(other) && part(other) && occupied.test(other)) return true;
        }
        return false;
    }

    boolean canBreak(T block) {
        T center = center(block);
        return center == null ? owner(block) == null : !occupied.test(center);
    }

    // Called only after vanilla removed the clicked member. Its marker is still present.
    int dismantle(T broken) {
        T center = owner(broken);
        if (center == null || !complete(center, broken) || occupied.test(center)) return 1;
        for (int i = 0; i < SIZE; i++) {
            T cell = at(center, i);
            link(cell, null);
            if (!cell.equals(broken)) remove(cell);
        }
        return SIZE;
    }
}
