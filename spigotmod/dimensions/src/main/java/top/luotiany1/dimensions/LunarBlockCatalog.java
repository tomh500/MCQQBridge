package top.luotiany1.dimensions;

import static top.luotiany1.dimensions.LunarBlockCatalog.Category.*;
import static top.luotiany1.dimensions.LunarBlockCatalog.ExistingFeature.*;
import static top.luotiany1.dimensions.LunarBlockCatalog.Module.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;

/** Stable ShengGala identities and implementation status for the 73 audited block registrations. */
final class LunarBlockCatalog {
    static final String NAMESPACE = "shenggaladimensions";

    enum Module {
        CORE("Core/API"),
        MARS("Mars"),
        ASTEROIDS("Asteroids");

        private final String auditLabel;

        Module(String auditLabel) {
            this.auditLabel = auditLabel;
        }

        String auditLabel() {
            return auditLabel;
        }
    }

    enum Registration { STANDARD, OPTIONAL_MOD, FLUID_PROVIDER }

    enum Category {
        ATMOSPHERE, BUILDING, ENERGY, FLUID, FOOD, LIGHTING, LIFEFORM, LOOT, MACHINE,
        MULTIBLOCK, NETWORK, TERRAIN, TRANSPORT
    }

    enum Status {
        /** An independent feature already covers the stated scope of this reference registration. */
        ADAPTED,
        /** The selected vanilla block supplies the shape and ordinary block properties. */
        CARRIER_ONLY,
        /** The carrier is a placeholder for gameplay that still needs a server implementation. */
        PLANNED
    }

    enum ExistingFeature {
        LUNAR_TERRAIN("lunar_terrain", Material.TUFF),
        LUNAR_COPPER("lunar_copper_ore", LunarMaterials.Mineral.COPPER.carrier()),
        LUNAR_TIN("lunar_tin_ore", LunarMaterials.Mineral.TIN.carrier()),
        LUNAR_CRYSTAL("lunar_crystal_ore", LunarMaterials.Mineral.CRYSTAL.carrier()),
        SURVEY_LAMP("survey_lamp", LunarMaterials.LAMP),
        ARRIVAL_PAD("lunar_arrival_pad", Material.POLISHED_DEEPSLATE),
        PRESSURE_HATCH("pressure_hatch_frame", Material.IRON_DOOR),
        PRESSURE_HATCH_CONTROLLER("pressure_hatch_controller", Material.NOTE_BLOCK);

        private final NamespacedKey key;
        private final Material carrier;

        ExistingFeature(String id, Material carrier) {
            this.key = new NamespacedKey(NAMESPACE, id);
            this.carrier = carrier;
        }

        NamespacedKey key() {
            return key;
        }

        Material carrier() {
            return carrier;
        }
    }

    record Source(Module module, String symbol, Registration registration) {}

    record Entry(NamespacedKey key, String displayName, Source source, Material carrier, Category category,
                 Status status, boolean decorativePlacement, List<ExistingFeature> existingFeatures, String scope) {
        Entry {
            existingFeatures = List.copyOf(existingFeatures);
        }

        String id() {
            return key.getKey();
        }

        Material placedCarrier() {
            return decorativePlacement ? carrier : Material.SMOOTH_STONE;
        }
    }

    private record SourceId(Module module, String symbol) {}

    private static final List<Entry> ENTRIES = List.of(
            planned(ASTEROIDS, "beamReceiver", "beam_intake", "定向能束接收器", Material.TARGET, ENERGY, "接收和计量定向能量"),
            planned(ASTEROIDS, "beamReflector", "beam_relay", "定向能束转发器", Material.LODESTONE, ENERGY, "转发路径和信号衰减"),
            planned(ASTEROIDS, "blockBasic", "asteroid_matrix", "小行星基岩", Material.BASALT, TERRAIN, "小行星地层、矿物和掉落变体"),
            decorative(ASTEROIDS, "blockDenseIce", "dense_ice", "致密冰", Material.BLUE_ICE, TERRAIN),
            planned(ASTEROIDS, "blockMinerBase", "extractor_berth", "采掘设备停靠底座", Material.POLISHED_BLACKSTONE, MACHINE, "组装和停靠采掘设备"),
            decorative(ASTEROIDS, "blockWalkway", "field_walkway", "野外通道板", Material.POLISHED_ANDESITE, BUILDING),
            planned(ASTEROIDS, "blockWalkwayOxygenPipe", "walkway_air_duct", "通气走道", Material.CUT_COPPER, NETWORK, "走道形状和气体连接"),
            planned(ASTEROIDS, "blockWalkwayWire", "walkway_power_bus", "通电走道", Material.EXPOSED_CUT_COPPER, NETWORK, "走道形状和电路连接"),
            planned(ASTEROIDS, "fakeTelepad", "relay_platform_cell", "中继平台组成格", Material.BARRIER, MULTIBLOCK, "组成格代理及父结构生命周期"),
            planned(ASTEROIDS, "minerBaseFull", "extractor_dock", "采掘设备泊位", Material.POLISHED_BLACKSTONE_BRICKS, MULTIBLOCK, "完整泊位、库存和充能"),
            planned(ASTEROIDS, "shortRangeTelepad", "relay_platform", "近程中继平台", Material.RESPAWN_ANCHOR, TRANSPORT, "双端配对、权限和传输"),
            planned(ASTEROIDS, "treasureChestTier2", "expedition_cache_mid", "远征补给箱", Material.TRAPPED_CHEST, LOOT, "解锁、存档和奖励表"),
            planned(ASTEROIDS, "treasureChestTier3", "expedition_cache_high", "深空补给箱", Material.ENDER_CHEST, LOOT, "解锁、存档和奖励表"),

            adapted(CORE, "airLockFrame", "pressure_hatch_frame", "承压舱门框架", MULTIBLOCK,
                    "邻接控制器驱动双半舱门。氧气网络及多格框架留待接入", PRESSURE_HATCH, PRESSURE_HATCH_CONTROLLER),
            adapted(CORE, "airLockSeal", "pressure_hatch_segment", "承压舱门密封片", ATMOSPHERE,
                    "双半舱门同步开闭，气密计算留待接入", PRESSURE_HATCH),
            planned(CORE, "aluminumWire", "power_conductor", "电力导体", Material.LIGHTNING_ROD, NETWORK, "邻接方向、容量和能量传输"),
            planned(CORE, "basicBlock", "foundry_stock", "冶金基材", Material.IRON_BLOCK, TERRAIN, "基础金属、矿种和建筑元数据变体"),
            adapted(CORE, "blockMoon", "lunar_regolith_family", "月面岩层", TERRAIN,
                    "既有月面地表及独立铜、锡、原创新晶矿，其他月面元数据仍待实现",
                    LUNAR_TERRAIN, LUNAR_COPPER, LUNAR_TIN, LUNAR_CRYSTAL),
            planned(CORE, "breatheableAir", "pressurized_air", "可呼吸气体单元", Material.CAVE_AIR, ATMOSPHERE, "气体区域、含氧量和生存判定"),
            planned(CORE, "brightAir", "illuminated_void", "照明气体单元", Material.LIGHT, LIGHTING, "无碰撞照明与清理"),
            planned(CORE, "brightBreatheableAir", "illuminated_pressure_cell", "照明承压单元", Material.LIGHT, ATMOSPHERE, "光照和气压叠加"),
            adapted(CORE, "brightLamp", "area_luminaire", "区域照明装置", LIGHTING,
                    "勘测灯支持合成、持续照明、放置和回收，定向照明及用电仍待实现", SURVEY_LAMP),
            planned(CORE, "cargoLoader", "freight_transfer", "货物装卸机", Material.DROPPER, MACHINE, "载具连接和装卸方向"),
            planned(CORE, "cheeseBlock", "ration_block", "远征口粮块", Material.CAKE, FOOD, "分次食用和剩余份量"),
            planned(CORE, "fakeBlock", "assembly_cell", "设备结构组成格", Material.BARRIER, MULTIBLOCK, "结构父块代理、拆除和重载"),
            planned(CORE, "fallenMeteor", "impact_fragment", "撞击残片", Material.MAGMA_BLOCK, TERRAIN, "撞击事件、冷却和掉落"),
            planned(CORE, "fuelLoader", "propellant_transfer", "推进剂加注机", Material.DISPENSER, MACHINE, "载具燃料接口和计量"),
            planned(CORE, "glowstoneTorch", "oxygen_independent_torch", "无氧照明火炬", Material.SOUL_TORCH, LIGHTING, "无氧环境照明和放置规则"),
            mapped(CORE, "landingPad", "flight_platform_parts", "航行平台组件", Material.POLISHED_DEEPSLATE,
                    TRANSPORT, true, "可合成的组件；3×3 完整平台中心可部署火箭"),
            adapted(CORE, "landingPadFull", "vehicle_platform", "载具整备平台", MULTIBLOCK,
                    "检测九块组件，允许部署和整备；完整起飞和着陆留待后续", ARRIVAL_PAD),
            planned(CORE, "machineBase", "workshop_station", "基础工坊机组", Material.BLAST_FURNACE, MACHINE, "基础加工机型和工作状态"),
            planned(CORE, "machineBase2", "component_station", "组件加工机组", Material.CRAFTER, MACHINE, "晶片和零件加工变体"),
            planned(CORE, "machineTiered", "power_station", "分级动力机组", Material.COPPER_BLOCK, MACHINE, "分级容量、能源流和存档"),
            decorative(CORE, "moonBricksStairs", "lunar_brick_stairs", "月岩砖楼梯", Material.TUFF_BRICK_STAIRS, BUILDING),
            decorative(CORE, "moonStoneStairs", "lunar_stone_stairs", "磨制月岩楼梯", Material.POLISHED_TUFF_STAIRS, BUILDING),
            planned(CORE, "nasaWorkbench", "flight_assembly_bench", "航行装配台", Material.SMITHING_TABLE, MACHINE, "蓝图和分级装配"),
            planned(CORE, "oxygenCollector", "air_harvester", "空气收集机", Material.COMPOSTER, ATMOSPHERE, "气体采集和储量"),
            planned(CORE, "oxygenCompressor", "air_pressure_pump", "气体加压机", Material.PISTON, ATMOSPHERE, "压缩、释压和储气容器"),
            planned(CORE, "oxygenDetector", "air_sensor", "气压传感器", Material.OBSERVER, ATMOSPHERE, "气压检测和红石输出"),
            planned(CORE, "oxygenDistributor", "air_distributor", "空气分配机", Material.DISPENSER, ATMOSPHERE, "气体覆盖范围和消耗"),
            planned(CORE, "oxygenPipe", "air_duct", "输气管", Material.COPPER_GRATE, NETWORK, "方向、连接和气体容量"),
            planned(CORE, "oxygenSealer", "air_regulator", "舱室调压机", Material.SMOOTH_QUARTZ, ATMOSPHERE, "舱室密封、供气和卸压"),
            planned(CORE, "parachest", "descent_supply_case", "降落补给箱", Material.BARREL, LOOT, "落地生成、归属和库存"),
            planned(CORE, "radioTelescope", "radio_array", "射电观测阵列", Material.LIGHTNING_ROD, MACHINE, "观测设备状态和控制入口"),
            planned(CORE, "refinery", "liquid_processor", "液体加工机", Material.BREWING_STAND, MACHINE, "槽体、加工和推进剂产出"),
            planned(CORE, "screen", "status_terminal", "监控显示终端", Material.CHISELED_COPPER, MACHINE, "显示内容、拼屏和客户端交互"),
            planned(CORE, "sealableBlock", "sealed_service_port", "气密管线口", Material.CUT_COPPER, NETWORK, "管线变体和气密性"),
            mapped(CORE, "slabGCDouble", "orbital_slab_double", "双层轨道板", Material.SMOOTH_STONE_SLAB,
                    BUILDING, false, "双层形状由轨道半板合并取得"),
            decorative(CORE, "slabGCHalf", "orbital_slab", "轨道半板", Material.SMOOTH_STONE_SLAB, BUILDING),
            planned(CORE, "solarPanel", "photovoltaic_array", "光伏阵列", Material.DAYLIGHT_DETECTOR, ENERGY, "日照、电力和阵列变体"),
            planned(CORE, "spaceStationBase", "orbital_hub", "轨道站核心", Material.BEACON, MULTIBLOCK, "轨道设施和归属"),
            planned(CORE, "spinThruster", "attitude_thruster", "姿态推进器", Material.OBSERVER, TRANSPORT, "方向、耗能和姿态控制"),
            planned(CORE, "telemetry", "telemetry_node", "遥测节点", Material.CALIBRATED_SCULK_SENSOR, NETWORK, "信号来源、配对和状态"),
            decorative(CORE, "tinStairs1", "tin_panel_stairs", "锡色板楼梯", Material.WAXED_CUT_COPPER_STAIRS, BUILDING),
            decorative(CORE, "tinStairs2", "tin_trim_stairs", "锡色镶边楼梯", Material.WAXED_EXPOSED_CUT_COPPER_STAIRS, BUILDING),
            planned(CORE, "treasureChestTier1", "expedition_cache_basic", "勘察补给箱", Material.CHEST, LOOT, "解锁、存档和奖励表"),
            planned(CORE, "unlitTorch", "pressure_torch_cold", "熄灭的承压火炬", Material.REDSTONE_TORCH, LIGHTING, "未点亮状态和周围气体"),
            planned(CORE, "unlitTorchLit", "pressure_torch_warm", "燃烧的承压火炬", Material.TORCH, LIGHTING, "活动照明和缺氧熄灭"),
            decorative(CORE, "wallGC", "orbital_wall", "轨道隔墙", Material.POLISHED_TUFF_WALL, BUILDING),
            scoped(CORE, "torch", Registration.OPTIONAL_MOD, "ceramic_torch_cold", "熄灭的陶制火炬",
                    Material.SOUL_TORCH, LIGHTING, "外部模组注册对应及熄灭状态"),
            scoped(CORE, "torchLit", Registration.OPTIONAL_MOD, "ceramic_torch_warm", "燃烧的陶制火炬",
                    Material.TORCH, LIGHTING, "外部模组注册对应及燃烧状态"),
            scoped(CORE, "GCBlocks.crudeOil", Registration.FLUID_PROVIDER, "unrefined_feedstock", "未精炼液体原料",
                    Material.BLACK_STAINED_GLASS, FLUID, "独立液体状态、流动和装桶"),
            scoped(CORE, "GCBlocks.fuel", Registration.FLUID_PROVIDER, "liquid_propellant", "液体推进剂",
                    Material.YELLOW_STAINED_GLASS, FLUID, "独立液体状态、装桶和机器供给"),

            planned(MARS, "creeperEgg", "volatile_egg", "不稳定卵", Material.TURTLE_EGG, LIFEFORM, "孵化条件和生物生成"),
            planned(MARS, "hydrogenPipe", "volatile_gas_duct", "轻质气体管", Material.WAXED_COPPER_GRATE, NETWORK, "独立气体种类、管线和容量"),
            planned(MARS, "machine", "planetary_control_station", "行星控制机组", Material.LECTERN, MACHINE, "控制机型、权限和任务状态"),
            planned(MARS, "machineT2", "planetary_process_station", "行星加工机组", Material.BLAST_FURNACE, MACHINE, "气体分离、液化等机型"),
            planned(MARS, "marsBlock", "red_planet_matrix", "赤岩地层", Material.RED_TERRACOTTA, TERRAIN, "赤岩矿物、地层及其他元数据变体"),
            decorative(MARS, "marsBricksStairs", "red_brick_stairs", "赤岩砖楼梯", Material.RED_SANDSTONE_STAIRS, BUILDING),
            decorative(MARS, "marsCobblestoneStairs", "red_rubble_stairs", "赤岩碎石楼梯", Material.POLISHED_GRANITE_STAIRS, BUILDING),
            planned(MARS, "rock", "dormant_capsule", "休眠生物囊", Material.SNIFFER_EGG, LIFEFORM, "卵变体、孵化和归属"),
            planned(MARS, "vine", "cave_tendrils", "洞穴垂藤", Material.CAVE_VINES, LIFEFORM, "生长、悬挂和接触效果"),
            scoped(MARS, "MarsBlocks.blockSludge", Registration.FLUID_PROVIDER, "bio_suspension", "生物悬浮液",
                    Material.LIME_STAINED_GLASS, FLUID, "流动、接触和生物互作")
    );

    private static final Map<NamespacedKey, Entry> BY_KEY = ENTRIES.stream()
            .collect(Collectors.toUnmodifiableMap(Entry::key, Function.identity()));
    private static final Map<SourceId, Entry> BY_SOURCE = ENTRIES.stream()
            .collect(Collectors.toUnmodifiableMap(
                    entry -> new SourceId(entry.source().module(), entry.source().symbol()), Function.identity()));

    private LunarBlockCatalog() {}

    static List<Entry> entries() {
        return ENTRIES;
    }

    static Optional<Entry> find(NamespacedKey key) {
        return key == null ? Optional.empty() : Optional.ofNullable(BY_KEY.get(key));
    }

    static Optional<Entry> find(String id) {
        if (id == null || id.isEmpty()) {
            return Optional.empty();
        }
        NamespacedKey key = NamespacedKey.fromString(id, null);
        if (key == null) {
            return Optional.empty();
        }
        return find(id.indexOf(':') < 0 ? catalogKey(key.getKey()) : key);
    }

    static Optional<Entry> findSource(Module module, String symbol) {
        return Optional.ofNullable(BY_SOURCE.get(new SourceId(module, symbol)));
    }

    private static NamespacedKey catalogKey(String id) {
        return new NamespacedKey(NAMESPACE, id);
    }

    private static Entry decorative(Module module, String symbol, String id, String displayName,
                                    Material carrier, Category category) {
        return mapped(module, symbol, id, displayName, carrier, category, true, "普通装饰放置，沿用原版方块几何");
    }

    private static Entry mapped(Module module, String symbol, String id, String displayName,
                                Material carrier, Category category, boolean placement, String scope) {
        return new Entry(catalogKey(id), displayName, new Source(module, symbol, Registration.STANDARD), carrier,
                category, Status.CARRIER_ONLY, placement, List.of(), scope);
    }

    private static Entry planned(Module module, String symbol, String id, String displayName,
                                 Material carrier, Category category, String scope) {
        return scoped(module, symbol, Registration.STANDARD, id, displayName, carrier, category, scope);
    }

    private static Entry scoped(Module module, String symbol, Registration registration, String id, String displayName,
                                Material carrier, Category category, String scope) {
        return new Entry(catalogKey(id), displayName, new Source(module, symbol, registration), carrier, category,
                Status.PLANNED, false, List.of(), scope);
    }

    private static Entry adapted(Module module, String symbol, String id, String displayName, Category category,
                                 String scope, ExistingFeature first, ExistingFeature... other) {
        List<ExistingFeature> features = new ArrayList<>(other.length + 1);
        features.add(first);
        features.addAll(List.of(other));
        return new Entry(catalogKey(id), displayName, new Source(module, symbol, Registration.STANDARD),
                first.carrier(), category, Status.ADAPTED, false, features, scope);
    }
}
