package top.luotiany1.dimensions;

public final class CatalogDisplaysTest {
    public static void main(String[] args) {
        assert LunarMaterials.oreModel(0) == null;
        assert "lunar_copper_ore".equals(LunarMaterials.oreModel(1));
        assert "lunar_tin_ore".equals(LunarMaterials.oreModel(2));
        assert "lunar_crystal_ore".equals(LunarMaterials.oreModel(3));
        assert LunarMaterials.oreModel(4) == null;
        assert LunarMaterials.oreModel(5) == null;
        assert !CatalogDisplays.hasDisplay(null);
        for (String id : new String[]{"flight_platform_parts", "earth_copper_ore", "dense_ice",
                "coal_generator", "flight_assembly_bench", "liquid_processor"}) {
            assert CatalogDisplays.hasDisplay(LunarBlockCatalog.find(id).orElseThrow()) : id;
        }
        System.out.println("PASS marked lunar ores and placed platform models");
    }
}
