package top.luotiany1.ddz;

import java.util.*;

record Slot(double x, double y, int card, int action) {
  static final double SCALE = .5;
  static List<Slot> layout(int count, int[] actions) {
    return layout(count, actions, new BitSet());
  }
  static List<Slot> layout(int count, int[] actions, BitSet selected) {
    List<Slot> slots = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      int row = i / 10,
        n = Math.min(10, count - 10 * row);
      slots.add(
        new Slot(((i % 10) - (n - 1) * .5) * .44 * SCALE, (.25 - row * .66 + (selected.get(i) ? .08 : 0)) * SCALE, i, -1)
      );
    }
    for (int i = 0; i < actions.length; i++) slots.add(
      new Slot(
        (i - (actions.length - 1) * .5) * .86 * SCALE,
        (count > 10 ? -1.05 : -.39) * SCALE,
        -1,
        actions[i]
      )
    );
    return slots;
  }

  boolean contains(double dx, double dy) {
    return (
      Math.abs(dx - x) < (card >= 0 ? .21 : .40) * SCALE &&
      Math.abs(dy - y) < (card >= 0 ? .29 : .14) * SCALE
    );
  }
}
