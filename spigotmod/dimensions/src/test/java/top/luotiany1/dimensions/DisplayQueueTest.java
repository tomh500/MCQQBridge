package top.luotiany1.dimensions;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class DisplayQueueTest {
    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }

    private static final class Work {
        final long id;
        int remaining;

        Work(long id, int remaining) {
            this.id = id;
            this.remaining = remaining;
        }
    }

    private static final class Scheduler {
        final boolean fixed;
        final DisplayQueue<Integer> normal = new DisplayQueue<>();
        final ArrayDeque<Integer> legacy = new ArrayDeque<>();
        final ArrayDeque<Integer> nearby = new ArrayDeque<>();
        final Set<Integer> priority = new HashSet<>();
        final Map<Integer, Work> pending = new HashMap<>();
        final Set<Long> completed = new HashSet<>();
        final Set<Integer> completedOwners = new HashSet<>();
        int turn;
        int maximum;
        long sequence;

        Scheduler(boolean fixed) { this.fixed = fixed; }

        int size() { return fixed ? normal.size() : legacy.size(); }

        void enqueue(int owner, int work, boolean urgent) {
            if (!pending.containsKey(owner)) {
                pending.put(owner, new Work(++sequence, work));
                if (fixed) normal.add(owner);
                else legacy.add(owner);
            }
            if (urgent && priority.add(owner)) nearby.add(owner);
        }

        void unload(int owner) {
            pending.remove(owner);
            normal.remove(owner);
            nearby.remove(owner);
            priority.remove(owner);
        }

        void removeNormal() {
            if (fixed) normal.remove();
            else legacy.remove();
        }

        void tick() {
            for (int budget = 256; budget > 0 && (size() > 0 || !nearby.isEmpty()); budget--) {
                boolean urgent = !nearby.isEmpty() && (++turn % 5 != 0 || size() == 0);
                int owner = urgent ? nearby.peek() : fixed ? normal.peek() : legacy.peek();
                if (!urgent && priority.contains(owner)) {
                    removeNormal();
                    continue;
                }
                var work = pending.get(owner);
                if (work != null && --work.remaining > 0) continue;
                if (urgent) {
                    nearby.remove();
                    priority.remove(owner);
                    if (fixed) normal.remove(owner);
                } else removeNormal();
                pending.remove(owner);
                if (work != null) {
                    check(completed.add(work.id));
                    completedOwners.add(owner);
                }
            }
            maximum = Math.max(maximum, size());
        }
    }

    private static Scheduler exercise(boolean fixed) {
        var scheduler = new Scheduler(fixed);
        for (int tick = 0; tick < 1000; tick++) {
            if (tick % 10 == 0) {
                for (int owner = 0; owner < 2500; owner++) scheduler.enqueue(owner, 1, true);
            }
            scheduler.tick();
            if (fixed) check(scheduler.size() <= 2500);
        }
        return scheduler;
    }

    public static void main(String[] args) {
        var queue = new DisplayQueue<Integer>();
        queue.add(1);
        queue.add(2);
        queue.add(1);
        check(queue.size() == 2 && queue.remove() == 1);
        queue.add(1);
        check(queue.remove() == 2 && queue.remove() == 1);
        check(queue.peek() == null);
        queue.add(3);
        queue.add(4);
        queue.remove(3);
        check(queue.size() == 1 && queue.peek() == 4);
        queue.clear();
        check(queue.isEmpty());

        var legacy = exercise(false);
        var fixed = exercise(true);
        check(legacy.size() > 25000);
        check(fixed.maximum <= 2500);
        for (int tick = 0; tick < 100 && !fixed.pending.isEmpty(); tick++) fixed.tick();
        check(fixed.pending.isEmpty() && fixed.size() == 0 && fixed.nearby.isEmpty());

        var fair = new Scheduler(true);
        fair.enqueue(-1, 4096, false);
        fair.enqueue(-2, 1, true);
        fair.unload(-2);
        for (int tick = 0; tick < 100; tick++) {
            if (tick % 10 == 0) {
                for (int owner = 0; owner < 2500; owner++) fair.enqueue(owner, 1, true);
            }
            fair.tick();
        }
        check(fair.completedOwners.contains(-1));
        check(!fair.completedOwners.contains(-2) && !fair.pending.containsKey(-2));
        System.out.println("Display queue FIFO, deduplication, reentry, fairness and unload passed");
        System.out.println("Legacy queued " + legacy.size() + ", fixed maximum " + fixed.maximum);
    }
}
