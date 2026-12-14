package top.luotiany1.ddz;

import java.util.*;

final class Rules {

  static final String[] NAMES = "3 4 5 6 7 8 9 10 J Q K A 2 小王 大王".split(
    " "
  );
  final String type;
  final int high, size;

  Rules(String t, int h, int n) {
    type = t;
    high = h;
    size = n;
  }

  boolean beats(Rules other) {
    if (other == null) return true;
    if (type.equals(other.type)) return size == other.size && high > other.high;
    return (
      type.equals("王炸") || (type.equals("炸弹") && !other.type.equals("王炸"))
    );
  }

  static Rules read(List<Integer> cards) {
    int n = cards.size();
    if (n == 0) return null;
    int[] c = new int[15];
    for (int r : cards) if (++c[r] > (r >= 13 ? 1 : 4)) return null;
    if (n == 2 && c[13] + c[14] == 2) return new Rules("王炸", 14, n);
    for (int r = 0; r < 15; r++) {
      if (c[r] == n) return new Rules(
        new String[] { "", "单张", "对子", "三张", "炸弹" }[n],
        r,
        n
      );
      if (c[r] == 4 && (n == 6 || (n == 8 && pairs(c, r, 1)))) return new Rules(
        n == 6 ? "四带二" : "四带两对",
        r,
        n
      );
    }
    for (int m = 1; m <= 2; m++) {
      int i = 0;
      while (i < 12 && c[i] == 0) i++;
      int j = i;
      while (j < 12 && c[j] == m) j++;
      if (j - i >= (m == 1 ? 5 : 3) && (j - i) * m == n) return new Rules(
        m == 1 ? "顺子" : "连对",
        j - 1,
        n
      );
    }
    for (int len = n / 3; len >= 1; len--) {
      if (n > 5 * len || n % len != 0) continue;
      for (int end = len == 1 ? 12 : 11; end >= len - 1; end--) {
        int start = end - len + 1,
          i = start;
        while (i <= end && c[i] == 3) i++;
        if (i <= end || (n == 5 * len && !pairs(c, start, len))) continue;
        return new Rules(
          (len == 1 ? "三" : "飞机") +
            new String[] { "", "带单", "带对" }[n / len - 3],
          end,
          n
        );
      }
    }
    return null;
  }

  static boolean pairs(int[] c, int skip, int len) {
    for (int i = 0; i < 15; i++) if (
      (i < skip || i >= skip + len) && c[i] != 0 && c[i] != 2
    ) return false;
    return true;
  }

  // Build the main run first, then fill wings from the remaining ranks.
  static List<Integer> hint(List<Integer> hand, Rules last) {
    Rules all = read(hand);
    if (all != null && all.beats(last)) return new ArrayList<>(hand);
    if (last == null) return Collections.singletonList(hand.get(0));
    int[] counts = new int[15];
    for (int r : hand) counts[r]++;
    for (int mult = 1; mult <= 4; mult++) for (int len = 1; len <= 12; len++) {
      if (len > 1 && mult == 4) continue;
      int extra = last.size - mult * len;
      if (
        extra < 0 ||
        (extra > 0 &&
          (mult < 3 ||
            (extra != (mult == 4 ? 2 : len) &&
              extra != (mult == 4 ? 4 : 2 * len))))
      ) continue;
      for (int i = 0; i + len <= (len == 1 ? 15 : 12); i++) {
        List<Integer> out = new ArrayList<>();
        for (int j = i; j < i + len && counts[j] >= mult; j++) out.addAll(
          Collections.nCopies(mult, j)
        );
        if (out.size() != mult * len) continue;
        boolean paired = extra == (mult == 4 ? 4 : len * 2);
        for (int j = 0; j < 15 && out.size() < last.size; j++) if (
          j < i || j >= i + len
        ) {
          int take = paired
            ? counts[j] >= 2
              ? 2
              : 0
            : Math.min(counts[j], last.size - out.size());
          out.addAll(Collections.nCopies(take, j));
        }
        Rules play = read(out);
        if (
          out.size() == last.size &&
          play != null &&
          play.beats(last) &&
          play.type.equals(last.type)
        ) return out;
      }
    }
    for (int i = 0; i < 13; i++) if (
      counts[i] == 4 && new Rules("炸弹", i, 4).beats(last)
    ) return Collections.nCopies(4, i);
    if (
      counts[13] + counts[14] == 2 && !last.type.equals("王炸")
    ) return Arrays.asList(13, 14);
    return Collections.emptyList();
  }

  static String text(List<Integer> cards) {
    StringJoiner j = new StringJoiner(" ");
    for (int r : cards) j.add(NAMES[r]);
    return j.toString();
  }
}
