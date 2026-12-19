package top.luotiany1.dimensions;

public final class CatalogDisplaysTest {
    public static void main(String[] args) {
        assert LunarMaterials.oreModel(0) == null;
        assert "lunar_copper_ore".equals(LunarMaterials.oreModel(1));
        assert "lunar_tin_ore".equals(LunarMaterials.oreModel(2));
        assert "lunar_crystal_ore".equals(LunarMaterials.oreModel(3));
        assert "survey_lamp".equals(LunarMaterials.oreModel(4));
        assert LunarMaterials.oreModel(5) == null;
        assert !CatalogDisplays.hasDisplay(null);
        for (boolean center : new boolean[]{false, true}) {
            var matrix = CatalogDisplays.padTransform(center);
            float bottom = matrix.m31() - matrix.m11() * .5f;
            assert Math.abs(bottom + .5f) < .0001;
            assert Math.abs(bottom + .5f + matrix.m11() * RocketPlatform.PAD_HEIGHT - (center ? .39 : .2)) < .0001;
        }
        for (String id : new String[]{"flight_platform_parts", "earth_tin_ore", "dense_ice",
                "coal_generator", "flight_assembly_bench", "liquid_processor"}) {
            assert CatalogDisplays.hasDisplay(LunarBlockCatalog.find(id).orElseThrow()) : id;
        }
        System.out.println("PASS marked lunar ores and placed platform models");
    }
}
