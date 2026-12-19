package top.luotiany1.dimensions;

public class SpaceAccessTest {
    public static void main(String[] args) {
        for (boolean use : new boolean[]{true, false}) {
            for (boolean admin : new boolean[]{true, false}) {
                SpaceAccess access = SpaceAccess.fromPermissions(!use, false, admin);
                SpaceAccess limited = SpaceAccess.fromPermissions(!use, true, admin);
                assert !limited.privileged();
                assert !limited.canTravel(true, false, false);
                assert limited.canTravel(true, false, true) == use;
                assert access.privileged() == (use && admin);
                assert access.canTravel(false, false, false);
                assert access.canTravel(true, false, false) == (use && admin);
                assert access.canTravel(true, true, false) == use;
                assert access.canTravel(true, false, true) == use;
            }
        }
        assert SpaceAccess.restricted("shenggala_lunar_terrain", false);
        assert SpaceAccess.restricted("custom", true);
        assert !SpaceAccess.restricted("world", false);
        System.out.println("PASS space access matrix");
    }
}
