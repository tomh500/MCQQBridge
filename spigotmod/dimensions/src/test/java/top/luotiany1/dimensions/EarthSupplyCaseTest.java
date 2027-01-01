package top.luotiany1.dimensions;

public final class EarthSupplyCaseTest {
    public static void main(String[] args) {
        assert EarthCargo.dispense(999, 0, true) == 0;
        assert EarthCargo.dispense(5000, 0, true) == 1000;
        assert EarthCargo.dispense(5000, 1, true) == 0;
        assert EarthCargo.dispense(662, 0, false) == 662;
        assert EarthCargo.dispense(662, 500, false) == 500;
        for (int stored = 0; stored <= 5000; stored++) {
            for (int fill = 0; fill <= 1000; fill++) {
                int amount = EarthCargo.dispense(stored, fill, false);
                assert amount >= 0 && amount <= stored && fill + amount <= 1000;
                assert stored == amount || fill + amount == 1000;
            }
        }
    }
}
