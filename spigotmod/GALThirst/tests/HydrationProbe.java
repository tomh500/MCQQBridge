package top.luotiany1.galthirst;
class HydrationProbe {
    static void expect(Object got, Object wanted) {
        if (!wanted.equals(got)) throw new AssertionError(got + " != " + wanted);
    }
    public static void main(String[] args) {
        var start = new ThirstPlugin.Hydration(20, 5, 0);
        expect(start.spend(19999), new ThirstPlugin.Hydration(20, 5, 19999));
        expect(start.spend(19999).spend(1), new ThirstPlugin.Hydration(20, 4, 0));
        expect(start.spend(120250), new ThirstPlugin.Hydration(19, 0, 250));
        expect(start.restore(6, 4), new ThirstPlugin.Hydration(20, 9, 0));
        expect(new ThirstPlugin.Hydration(19, 19, 250).restore(6, 4), new ThirstPlugin.Hydration(20, 20, 250));
        expect(new ThirstPlugin.Hydration(1, 0, 0).spend(40000), new ThirstPlugin.Hydration(0, 0, 0));
        System.out.println("PASS relaxed threshold, reserve-first depletion, carry and restore cap");
    }
}
