package top.luotiany1.dimensions;

import java.util.List;
import java.util.UUID;

public final class DisplayRangePolicyTest {
    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }

    public static void main(String[] args) {
        var world = new UUID(0, 1);
        var otherWorld = new UUID(0, 2);
        var players = List.of(new DisplayRangePolicy.Observer(world, 0, 64, 0));
        check(DisplayRangePolicy.visible(world, 96, 64, 0, players));
        check(!DisplayRangePolicy.visible(world, 96.001, 64, 0, players));
        check(DisplayRangePolicy.visible(world, 0, 160, 0, players));
        check(!DisplayRangePolicy.visible(world, 0, 160.001, 0, players));
        check(!DisplayRangePolicy.visible(world, 70, 64, 70, players));
        check(!DisplayRangePolicy.visible(otherWorld, 0, 64, 0, players));
        check(!DisplayRangePolicy.visible(world, 0, 64, 0, List.of()));
        check(DisplayRangePolicy.visible(world, 200, 64, 0,
                List.of(players.getFirst(), new DisplayRangePolicy.Observer(world, 201, 64, 0))));
        for (String id : List.of("earth_tin_ore", "earth_aluminum_ore", "earth_silicon_ore", "unrefined_feedstock")) {
            check(DisplayRangePolicy.managed(id));
        }
        for (String id : List.of("survey_lamp", "lunar_tin_ore", "liquid_propellant", "coal_generator", "flight_platform_parts")) {
            check(!DisplayRangePolicy.managed(id));
        }
        check(!DisplayRangePolicy.managed(null));
        System.out.println("Display range boundaries, worlds, multiple players and model scope passed");
    }
}
