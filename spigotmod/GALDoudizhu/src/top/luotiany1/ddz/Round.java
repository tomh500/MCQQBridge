package top.luotiany1.ddz;

import java.util.*;

final class Round {

  final List<List<Integer>> hands = new ArrayList<>();
  final List<Integer> bottom = new ArrayList<>();
  final boolean[] open = new boolean[3];
  int turn,
    boss = -1,
    declines,
    skips;
  Rules last;
  String table = "叫地主";

  Round() {
    List<Integer> deck = new ArrayList<>();
    for (int i = 0; i < 54; i++) deck.add(i < 52 ? i / 4 : i - 39);
    Collections.shuffle(deck);
    for (int i = 0; i < 3; i++) {
      List<Integer> h = new ArrayList<>(deck.subList(i * 17, i * 17 + 17));
      Collections.sort(h);
      hands.add(h);
    }
    bottom.addAll(deck.subList(51, 54));
    turn = new Random().nextInt(3);
  }

  void bid(boolean yes) {
    if (yes) {
      boss = turn;
      List<Integer> hand = hands.get(turn);
      hand.addAll(bottom);
      Collections.sort(hand);
      table = "地主首出";
    } else {
      declines++;
      next();
    }
  }

  void next() {
    turn = (turn + 1) % 3;
  }

  void pass() {
    if (last == null) throw new IllegalArgumentException("首家不能跳过");
    next();
    if (++skips == 2) {
      last = null;
      skips = 0;
      table = "自由出牌";
    }
  }

  void play(List<Integer> picked) {
    Rules move = Rules.read(picked);
    if (move == null || !move.beats(last)) throw new IllegalArgumentException(
      "牌型不合法或没有压过上家"
    );
    List<Integer> copy = new ArrayList<>(hands.get(turn));
    for (Integer r : picked)
      if (!copy.remove(r)) throw new IllegalArgumentException("手中没有这些牌");
    hands.set(turn, copy);
    last = move;
    skips = 0;
    table = move.type + " " + Rules.text(picked);
    next();
  }
}
