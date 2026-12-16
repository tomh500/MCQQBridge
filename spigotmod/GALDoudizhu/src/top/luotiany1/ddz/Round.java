package top.luotiany1.ddz;

import java.util.*;

final class Round {

  // IDs 0..51 run from three to two, in spades/hearts/clubs/diamonds order.
  final List<List<Integer>> cards = new ArrayList<>();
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
    for (int i = 0; i < 54; i++) deck.add(i);
    Collections.shuffle(deck);
    for (int i = 0; i < 3; i++) {
      List<Integer> hand = new ArrayList<>(deck.subList(i * 17, i * 17 + 17));
      Collections.sort(hand);
      cards.add(hand);
    }
    bottom.addAll(deck.subList(51, 54));
    turn = new Random().nextInt(3);
  }

  static int rank(int id) {
    return id < 52 ? id / 4 : id - 39;
  }

  static String face(int id) {
    return (
      (id < 52 ? "♠♥♣♦".substring(id % 4, (id % 4) + 1) : "") +
      Rules.NAMES[rank(id)]
    );
  }

  static String faces(List<Integer> ids) {
    return String.join(" ", ids.stream().map(Round::face).toList());
  }

  List<Integer> ranks(int player) {
    return cards.get(player).stream().map(Round::rank).toList();
  }

  void bid(boolean yes) {
    if (yes) {
      boss = turn;
      List<Integer> hand = cards.get(turn);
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

  List<Integer> pick(BitSet selected, int player) {
    List<Integer> hand = cards.get(player);
    return selected.stream().mapToObj(hand::get).toList();
  }

  BitSet hint(int player) {
    List<Integer> hand = ranks(player);
    BitSet selected = new BitSet();
    for (Integer r : Rules.hint(hand, last))
      selected.set(selected.nextClearBit(hand.indexOf(r)));
    return selected;
  }

  void play(BitSet selection) {
    List<Integer> picked = pick(selection, turn);
    Rules move = Rules.read(picked.stream().map(Round::rank).toList());
    if (move == null || !move.beats(last)) throw new IllegalArgumentException(
      "牌型不合法或没有压过上家"
    );
    cards.get(turn).removeAll(picked);
    last = move;
    skips = 0;
    table = move.type + " " + faces(picked);
    next();
  }

  int[] options(int player) {
    if (turn != player) return new int[] { 5, 6 };
    if (boss < 0) return new int[] { 4, 3, 5, 6 };
    return last == null
      ? new int[] { 0, 2, 5, 6 }
      : new int[] { 0, 1, 2, 5, 6 };
  }

  int onTimeout(BitSet selection) {
    selection.clear();
    if (boss < 0) return 3;
    if (last != null) return 1;
    selection.set(0);
    return 0;
  }
}
