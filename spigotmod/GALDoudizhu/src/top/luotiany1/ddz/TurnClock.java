package top.luotiany1.ddz;

final class TurnClock {

  static final int LIMIT = 25;
  private long end;

  void restart(long now) {
    end = now + LIMIT * 1_000_000_000L;
  }

  int seconds(long now) {
    return (int) ((Math.max(0L, end - now) + 999_999_999L) / 1_000_000_000L);
  }
}
