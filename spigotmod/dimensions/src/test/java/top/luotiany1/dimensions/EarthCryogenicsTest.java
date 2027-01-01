package top.luotiany1.dimensions;

public final class EarthCryogenicsTest {
    public static void main(String[] args) {
        var status = EarthCryogenics.info(false, true, 21);
        if (!status.contains("已占用") || !status.contains("上方需两格净空") || !status.contains("2 秒"))
            throw new AssertionError("chamber status");
        if (EarthCryogenics.remaining(0, null) != 0 || EarthCryogenics.remaining(20, 20) != 6000
                || EarthCryogenics.remaining(6019, 20) != 1 || EarthCryogenics.remaining(6020, 20) != 0
                || EarthCryogenics.remaining(20, 999) != 0 || EarthCryogenics.remaining(20, -1) != 0)
            throw new AssertionError("cooldown");
        if (EarthCryogenics.enough(0, 0, 0) || EarthCryogenics.enough(2, 0, 0)
                || !EarthCryogenics.enough(3, 2, 66) || EarthCryogenics.enough(3, 2, 67)
                || !EarthCryogenics.enough(1, 1, 100) || EarthCryogenics.enough(1, 1, 101))
            throw new AssertionError("sleep vote");
        if (EarthCryogenics.untilMorning(12541) != 0 || EarthCryogenics.untilMorning(12542) != 11458
                || EarthCryogenics.untilMorning(23459) != 541 || EarthCryogenics.untilMorning(23460) != 0
                || EarthCryogenics.untilMorning(0) != 0)
            throw new AssertionError("night bounds");
        System.out.println("EarthCryogenicsTest OK");
    }
}
