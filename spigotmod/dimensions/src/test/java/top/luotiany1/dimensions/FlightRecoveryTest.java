package top.luotiany1.dimensions;

import java.util.UUID;

public final class FlightRecoveryTest {
    public static void main(String[] args) {
        var point = new FlightRecovery(UUID.randomUUID(), -12.5, 64.4, 90.5, 180, -20);
        assert point.equals(FlightRecovery.decode(point.encode()));
        assert FlightRecovery.decode(null) == null;
        for (String bad : new String[]{"", "invalid,1,2,3,4,5", point.world() + ",1,2,3,4",
                point.world() + ",NaN,2,3,4,5", point.world() + ",1,Infinity,3,4,5",
                point.world() + ",1,2,3,4,-Infinity", point.world() + ",1,2,3,4,5,6"}) {
            assert FlightRecovery.decode(bad) == null : bad;
        }
        System.out.println("PASS persisted flight recovery coordinates and malformed data");
    }
}
