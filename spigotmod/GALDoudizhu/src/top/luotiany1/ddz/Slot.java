package top.luotiany1.ddz;

import java.util.*;

record Slot(double x, double y, int card, int action) {
  static List<Slot> layout(int count, int[] actions) {
    List<Slot> slots = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      int row = i / 10,
        n = Math.min(10, count - 10 * row);
      slots.add(
        new Slot(((i % 10) - (n - 1) * .5) * .54, .56 - row * .72, i, -1)
      );
    }
    for (int i = 0; i < actions.length; i++) slots.add(
      new Slot(
        (i - (actions.length - 1) * .5) * 1.18,
        count > 10 ? -.87 : -.16,
        -1,
        actions[i]
      )
    );
    return slots;
  }

  boolean contains(double dx, double dy) {
    return (
      Math.abs(dx - x) < (card >= 0 ? .27 : .57) &&
      Math.abs(dy - y) < (card >= 0 ? .35 : .22)
    );
  }
}
