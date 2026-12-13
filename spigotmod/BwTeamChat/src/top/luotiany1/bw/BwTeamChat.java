package top.luotiany1.bw;

import com.andrei1058.bedwars.arena.Arena;
import com.andrei1058.bedwars.api.arena.GameState;
import com.andrei1058.bedwars.api.arena.IArena;
import com.andrei1058.bedwars.api.arena.team.ITeam;
import com.andrei1058.bedwars.api.language.Language;
import com.andrei1058.bedwars.api.language.Messages;
import java.util.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.plugin.java.JavaPlugin;

public final class BwTeamChat extends JavaPlugin implements Listener {
    private final Set<AsyncPlayerChatEvent> escaped =
        Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));

    @Override public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
    }

    // CraftPlayer.chat from /shout and MCQQ's moderation event are synchronous.
    // Prevent typed shortcuts from consuming /shout cooldown or changing channels.
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void protect(AsyncPlayerChatEvent event) {
        if (!event.isAsynchronous()) return;
        Player player = event.getPlayer();
        IArena arena = Arena.getArenaByPlayer(player);
        if (arena == null || arena.getStatus() != GameState.playing) return;
        String text = event.getMessage();
        if (text.startsWith("!") || text.startsWith("shout") || text.startsWith("SHOUT")
                || text.startsWith(Language.getMsg(player, Messages.MEANING_SHOUT))) {
            escaped.add(event);
            event.setMessage("\u200B" + text);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void restrict(AsyncPlayerChatEvent event) {
        if (escaped.remove(event) && event.getMessage().startsWith("\u200B"))
            event.setMessage(event.getMessage().substring(1));
        if (event.isCancelled() || !event.isAsynchronous()) return;
        Player sender = event.getPlayer();
        IArena arena = Arena.getArenaByPlayer(sender);
        if (arena == null || arena.getStatus() != GameState.playing) return;
        if (arena.isSpectator(sender)) {
            event.getRecipients().retainAll(arena.getSpectators());
            return;
        }
        ITeam team = arena.getTeam(sender);
        if (team == null) {
            event.setCancelled(true);
            return;
        }
        // Solo games normally use the global format and include spectators.
        event.getRecipients().retainAll(team.getMembers());
        if (arena.getMaxInTeam() == 1)
            event.setFormat("§7[队伍] §f%1$s §7> §f%2$s");
    }
}
