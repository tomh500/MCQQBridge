package top.luotiany1.ddz;

import java.util.*;

public class Test {

  static List<Integer> ranks(String s) {
    List<Integer> l = new ArrayList<>();
    for (char c : s.toCharArray()) l.add("3456789TJQKA2xy".indexOf(c));
    return l;
  }

  static void check(String s, String type) {
    Rules r = Rules.read(ranks(s));
    assert Objects.equals(type, r == null ? null : r.type) : s;
  }

  public static void main(String[] args) {
    check("34567", "顺子");
    check("TJQKA2", null);
    check("334455", "连对");
    check("3334", "三带单");
    check("33344", "三带对");
    check("333444", "飞机");
    check("33344456", "飞机带单");
    check("3334445566", "飞机带对");
    check("33335566", "四带两对");
    check("333345", "四带二");
    check("3333", "炸弹");
    check("xy", "王炸");
    check("33", "对子");
    check("333", "三张");
    check("AA22", null);
    check("AAA222", null);
    assert Rules.read(ranks("xy")).beats(Rules.read(ranks("2222")));
    assert !Rules.read(ranks("3333")).beats(Rules.read(ranks("xy")));
    for (String[] pair : new String[][] {
      { "3334445566", "444555667788" },
      { "33334455", "44445566" },
      { "34567", "456789" },
      { "33344456", "44455578" },
      { "33344", "44455" },
      { "334455", "445566" },
      { "33", "4444" },
      { "2222", "xy" },
    }) {
      Rules last = Rules.read(ranks(pair[0]));
      assert Rules.read(Rules.hint(ranks(pair[1]), last)).beats(last);
    }
    for (int n = 0; n < 500; n++) {
      Round g = new Round();
      assert g.bottom.size() == 3;
      g.bid(false);
      g.bid(false);
      g.bid(true);
      assert g.hands.get(g.boss).size() == 20;
      int[] count = new int[15];
      for (List<Integer> h : g.hands) for (int r : h) count[r]++;
      for (int r = 0; r < 15; r++) assert count[r] == (r < 13 ? 4 : 1);
      try {
        g.pass();
        throw new AssertionError();
      } catch (IllegalArgumentException expected) {}
      for (int i = 0; ; i++) {
        assert i < 163;
        int who = g.turn;
        List<Integer> hint = Rules.hint(g.hands.get(who), g.last);
        if (hint.isEmpty()) g.pass();
        else g.play(hint);
        if (g.hands.get(who).isEmpty()) break;
      }
    }
    System.out.println("Rules + 500 rounds OK");
  }
}
