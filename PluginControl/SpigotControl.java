package top.luotiany1.plugincontrol;

import org.bukkit.command.*;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.*;
import org.bukkit.plugin.java.*;
import java.io.File;
import java.lang.reflect.Method;
import java.net.URLClassLoader;
import java.util.*;
import java.util.logging.Level;

import static top.luotiany1.plugincontrol.Control.*;

public final class SpigotControl extends JavaPlugin {
    private Lifecycle lifecycle;
    public void onEnable() {
        lifecycle = new Lifecycle(getDataFolder().getParentFile());
    }

    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (sender != getServer().getConsoleSender()) return true;
        try {
            require(getServer().isPrimaryThread(), "Run on server thread");
            sender.sendMessage(lifecycle.execute(args));
        } catch (Exception | LinkageError e) {
            getLogger().log(Level.WARNING, e.getMessage(), e);
        }
        return true;
    }

    private final class Lifecycle extends Control<Plugin, PluginDescriptionFile> {
        final SimplePluginManager manager = (SimplePluginManager) getServer().getPluginManager();
        Lifecycle(File root) { super(root); }

        Plugin find(String name) {
            for (Plugin plugin : manager.getPlugins())
                if (name.equalsIgnoreCase(plugin.getName())) return plugin;
            return null;
        }

        File source(Plugin plugin) throws Exception {
            Method method = JavaPlugin.class.getDeclaredMethod("getFile");
            method.setAccessible(true);
            return (File) method.invoke(plugin);
        }

        String name(Plugin plugin) { return plugin.getName(); }

        void supported(PluginDescriptionFile d) {
            require(d.getLoad() == PluginLoadOrder.POSTWORLD && d.getLoadBefore().isEmpty(),
                    "Startup ordering requires restart");
            try {
                require(d.getLibraries().isEmpty() && d.getProvides().isEmpty(),
                        "Libraries and provided aliases require restart");
            } catch (NoSuchMethodError legacy) {
                // 1.12.2 has neither field.
            }
        }

        PluginDescriptionFile inspect(File file, Plugin old) throws Exception {
            PluginDescriptionFile d = getPluginLoader().getPluginDescription(file);
            verify(file, d.getName(), d.getMain());
            supported(d);
            require(manager.getPlugin(d.getName()) == old && find(d.getName()) == old,
                    "Name mismatch or already loaded");
            require(!new File(getServer().getUpdateFolderFile(), file.getName()).exists(),
                    "Pending server update");
            for (String dep : d.getDepend())
                require(manager.isPluginEnabled(dep) && manager.getPlugin(dep) != old,
                        "Missing dependency " + dep);
            return d;
        }

        void sync() throws Exception {
            try {
                getServer().getClass().getMethod("syncCommands").invoke(getServer());
                for (org.bukkit.entity.Player player : getServer().getOnlinePlayers()) player.updateCommands();
            } catch (NoSuchMethodException legacy) {
                // Legacy commands use the live map directly.
            }
        }

        void unload(Plugin plugin) throws Exception {
            supported(plugin.getDescription());
            for (Plugin other : manager.getPlugins()) {
                if (other == plugin) continue;
                PluginDescriptionFile d = other.getDescription();
                require(!contains(d.getDepend(), name(plugin)) && !contains(d.getSoftDepend(), name(plugin)),
                        "Unload dependent first: " + name(other));
            }
            require(getServer().getScheduler().getActiveWorkers().stream().noneMatch(w -> w.getOwner() == plugin),
                    "Async task still running");
            detach(plugin);
            sync();
        }

        void detach(Plugin plugin) throws Exception {
            URLClassLoader loader = (URLClassLoader) plugin.getClass().getClassLoader();
            require(loader.getClass().getName().equals("org.bukkit.plugin.java.PluginClassLoader"),
                    "Unsupported class loader");
            List<?> plugins = (List<?>) field(SimplePluginManager.class, manager, "plugins");
            Map<?,?> names = (Map<?,?>) field(SimplePluginManager.class, manager, "lookupNames");
            SimpleCommandMap map = (SimpleCommandMap) field(SimplePluginManager.class, manager, "commandMap");
            Map<?,?> commands = (Map<?,?>) field(SimpleCommandMap.class, map, "knownCommands");
            List<?> loaders = (List<?>) field(JavaPluginLoader.class, plugin.getPluginLoader(), "loaders");
            manager.disablePlugin(plugin);
            require(!plugin.isEnabled(), "Disable failed");
            HandlerList.unregisterAll(plugin);
            getServer().getScheduler().cancelTasks(plugin);
            getServer().getServicesManager().unregisterAll(plugin);
            getServer().getMessenger().unregisterIncomingPluginChannel(plugin);
            getServer().getMessenger().unregisterOutgoingPluginChannel(plugin);
            for (org.bukkit.permissions.Permission permission : plugin.getDescription().getPermissions())
                if (manager.getPermission(permission.getName()) == permission) {
                    // Spigot rebuilds default sets only while the node is registered.
                    permission.setDefault(org.bukkit.permissions.PermissionDefault.FALSE);
                    manager.removePermission(permission);
                }
            Set<Command> owned = new HashSet<Command>();
            for (Object value : commands.values()) {
                if (!(value instanceof Command)) continue;
                Command c = (Command) value;
                if ((c instanceof PluginIdentifiableCommand
                        && ((PluginIdentifiableCommand) c).getPlugin() == plugin)
                        || c.getClass().getClassLoader() == loader) owned.add(c);
            }
            commands.values().removeIf(owned::contains);
            for (Command c : owned) c.unregister(map);
            names.values().removeIf(p -> p == plugin);
            plugins.remove(plugin);
            loaders.remove(loader);
            loader.close();
            dependencies(manager, name(plugin), null, null);
        }

        Plugin load(File file, PluginDescriptionFile d) throws Exception {
            Plugin plugin = manager.loadPlugin(file);
            require(plugin != null, "Loader refused plugin");
            try {
                dependencies(manager, d.getName(), d.getDepend(), d.getSoftDepend());
                plugin.onLoad();
                for (org.bukkit.permissions.Permission permission : plugin.getDescription().getPermissions()) manager.addPermission(permission);
                // JavaPluginLoader logs onEnable failures and can leave isEnabled true.
                java.util.logging.Logger logger = getServer().getLogger();
                Throwable[] error = new Throwable[1];
                String prefix = "Error occurred while enabling " + d.getFullName() + " ";
                java.util.logging.Handler watcher = new java.util.logging.Handler() {
                    public void publish(java.util.logging.LogRecord record) {
                        if (record.getThrown() != null && record.getMessage() != null
                                && (record.getMessage() + " ").startsWith(prefix))
                            error[0] = record.getThrown();
                    }
                    public void flush() {}
                    public void close() {}
                };
                logger.addHandler(watcher);
                try {
                    manager.enablePlugin(plugin);
                } finally {
                    logger.removeHandler(watcher);
                }
                if (error[0] != null) throw new IllegalStateException("Enable failed", error[0]);
                require(plugin.isEnabled(), "Enable failed");
                sync();
                return plugin;
            } catch (Throwable failure) {
                detach(plugin);
                sync();
                throw new IllegalStateException("Plugin startup failed", failure);
            }
        }
    }
}
