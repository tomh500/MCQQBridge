package top.luotiany1.touchcombat;

final class CombatRules {
    private CombatRules() {}

    static boolean enabled(boolean deviceEligible, boolean javaSelected) {
        return deviceEligible && !javaSelected;
    }

    // Unenchanted damage in HP, including the player's one-point base.
    static int bedrockDamage(String name) {
        if (name.equals("TRIDENT")) return 9;
        if (name.equals("MACE")) return 6;
        int separator = name.indexOf('_');
        if (separator < 0) return 0;
        int tier = switch (name.substring(0,separator)) {
            case "GOLDEN", "WOODEN" -> 0;
            case "STONE", "COPPER" -> 1;
            case "IRON" -> 2;
            case "DIAMOND" -> 3;
            case "NETHERITE" -> 4;
            default -> -1;
        };
        if (tier < 0) return 0;
        return switch (name.substring(separator + 1)) {
            case "SWORD" -> 5 + tier;
            case "AXE" -> 4 + tier;
            case "PICKAXE", "HOE" -> 3 + tier;
            case "SHOVEL" -> 2 + tier;
            default -> 0;
        };
    }

    static double adjusted(double damage, double vanilla, double bedrock, int sharpness, boolean critical) {
        return adjusted(damage, vanilla, bedrock, sharpness, critical, 0, 0);
    }

    static double adjusted(double damage, double vanilla, double bedrock, int sharpness, boolean critical,
                           int javaTargetLevel, int bedrockTargetLevel) {
        if (javaTargetLevel < 0 || bedrockTargetLevel < 0 || javaTargetLevel > 5 || bedrockTargetLevel > 5) return damage;
        if (bedrock <= 0 || vanilla <= 0 || damage <= 0 || sharpness < 0 || sharpness > 5) return damage;
        double multiplier = critical ? 1.5 : 1;
        double javaBonus = sharpness == 0 ? 0 : 0.5 * (sharpness + 1);
        return Math.max(0, damage + (bedrock - vanilla + 1.25 * sharpness + 2.5 * bedrockTargetLevel) * multiplier - javaBonus - 2.5 * javaTargetLevel);
    }
}
