package top.luotiany1.dimensions;

public final class OxygenTest {
    public static top.luotiany1.mcqq.crossplay.GalProgram program() { return LunarLifeSupport.TELEMETRY; }

    public static void main(String[] args) {
        int oxygen = LunarLifeSupport.next(0, true, 0);
        for (int i = 180; i > 0; i--) {
            if (oxygen != i) throw new AssertionError("Unexpected reserve");
            oxygen = LunarLifeSupport.next(oxygen, false, 0);
        }
        if (oxygen != 0 || LunarLifeSupport.next(0, false, 0) != 0) throw new AssertionError();
        for (int tank : new int[]{60, 120, 180}) {
            if (LunarLifeSupport.next(1, false, tank) != tank) throw new AssertionError();
        }
        for (var tank : EarthOxygen.Tank.values()) {
            if (!EarthOxygen.transferable("oxygen_compressor", 0, tank.capacity, 0)
                    || EarthOxygen.transferable("oxygen_compressor", tank.capacity, tank.capacity, 0)
                    || EarthOxygen.transferable("oxygen_decompressor", 8, tank.capacity, 0)
                    || !EarthOxygen.transferable("oxygen_decompressor", 9, tank.capacity, 1199)
                    || EarthOxygen.transferable("oxygen_storage_module", 9, tank.capacity, 60000)
                    || EarthOxygen.transferable("air_distributor", 9, tank.capacity, 0)) throw new AssertionError(tank);
            int units = (tank.ordinal() + 1) * 900;
            if (EarthOxygen.Tank.find(tank.baseId) != tank || tank.damage(0) != units
                    || tank.damage(tank.capacity) != 0 || tank.damage(tank.capacity / 2) != units / 2
                    || tank.damage(1) != units - 1 || tank.damage(-1) != units
                    || tank.damage(Integer.MAX_VALUE) != 0) throw new AssertionError(tank);
            if (tank.capacity != units * 9 || EarthOxygen.Tank.find(tank.full) != tank
                    || EarthOxygen.Tank.find(tank.empty) != tank) throw new AssertionError(tank);
            int ticks = 0;
            for (int i = 0; i < units / 20; i++) {
                int intake = EarthOxygen.intake(ticks, tank.capacity);
                if (intake != 20) throw new AssertionError(tank);
                ticks += intake * EarthOxygen.BREATH_TICKS;
                if (tank.damage(ticks) != units - (i + 1) * 20) throw new AssertionError(tank);
            }
            if (EarthOxygen.intake(ticks, tank.capacity) != 0
                    || EarthOxygen.intake(ticks - 20, tank.capacity) != 3) throw new AssertionError(tank);
            for (int seconds = 0; seconds < 405 * (tank.ordinal() + 1); seconds++) {
                if (ticks <= 0 || LunarLifeSupport.next(180, false, 1) != 180) throw new AssertionError(tank);
                ticks -= 20;
            }
            if (ticks != 0) throw new AssertionError(tank);
        }
        System.out.println("PASS oxygen drain, emergency threshold, pad and three tanks");
    }
}
