package top.luotiany1.status;

import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

final class NativeStatistics {
    static Map<String, Object> capture(Player player) {
        Map<String, Object> nativeData = new LinkedHashMap<>();
        Plugin bedWars = Bukkit.getPluginManager().getPlugin("BedWars1058");
        if (bedWars == null || !bedWars.isEnabled()) return nativeData;
        Map<String, Object> data = new LinkedHashMap<>();
        nativeData.put("bedwars1058", data);
        try {
            Object manager = bedWars.getClass().getMethod("getStatsManager").invoke(null);
            Object cached = manager.getClass().getMethod("getUnsafe", UUID.class).invoke(manager, player.getUniqueId());
            data.put("available", cached != null);
            data.put("source", "online_cache");
            if (cached == null) return nativeData;
            String[][] fields = {
                {"wins", "getWins"}, {"kills", "getKills"}, {"final_kills", "getFinalKills"},
                {"losses", "getLosses"}, {"deaths", "getDeaths"}, {"final_deaths", "getFinalDeaths"},
                {"beds_destroyed", "getBedsDestroyed"}, {"games_played", "getGamesPlayed"},
                {"total_kills", "getTotalKills"}, {"first_play", "getFirstPlay"}, {"last_play", "getLastPlay"}
            };
            for (String[] field : fields) {
                Object value = cached.getClass().getMethod(field[1]).invoke(cached);
                if (value != null) data.put(field[0], value);
            }
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            data.clear();
            data.put("available", false);
            data.put("error", unavailable.getClass().getSimpleName());
        }
        return nativeData;
    }
}
