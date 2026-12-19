package top.luotiany1.dimensions;

import org.bukkit.GameMode;
import org.bukkit.entity.AbstractArrow.PickupStatus;

public final class EarthMeteorChunkTest {
    public static void main(String[] args) {
        int heat = EarthMeteorChunk.HEAT_TICKS;
        for (int seconds = 0; seconds < 90; seconds++) {
            assert heat > 0;
            heat = EarthMeteorChunk.cooled(heat);
        }
        assert heat == 0;
        assert EarthMeteorChunk.cooled(Integer.MIN_VALUE) == 0;
        assert EarthMeteorChunk.cooled(Integer.MAX_VALUE) == 1780;
        assert EarthMeteorChunk.shot(null, GameMode.SURVIVAL) == null;
        assert EarthMeteorChunk.shot("PAPER", GameMode.SURVIVAL) == null;
        assert EarthMeteorChunk.shot(EarthMeteorChunk.HOT, GameMode.ADVENTURE) == null;
        assert EarthMeteorChunk.shot(EarthMeteorChunk.COLD, GameMode.SPECTATOR) == null;
        for (var mode : new GameMode[]{GameMode.SURVIVAL, GameMode.CREATIVE}) {
            var expected = mode == GameMode.CREATIVE ? PickupStatus.CREATIVE_ONLY : PickupStatus.ALLOWED;
            var hot = EarthMeteorChunk.shot(EarthMeteorChunk.HOT, mode);
            var cold = EarthMeteorChunk.shot(EarthMeteorChunk.COLD, mode);
            assert hot.status() == expected && cold.status() == expected;
            assert hot.pickup().equals(cold.pickup()) && cold.pickup().equals(EarthMeteorChunk.COLD);
            assert hot.burning() == 400 && cold.burning() == 0;
        }
        System.out.println("PASS 90s cooling, hot and cold pickup identity, game modes, rejected carriers");
    }
}
