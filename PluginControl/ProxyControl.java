package top.luotiany1.plugincontrol;

import net.md_5.bungee.api.*;
import net.md_5.bungee.api.plugin.*;
import org.yaml.snakeyaml.Yaml;
import java.io.File;
import java.net.URLClassLoader;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.jar.JarFile;
import java.util.logging.Level;
import static top.luotiany1.plugincontrol.Control.*;

public final class ProxyControl extends Plugin {
    public void onEnable() {
        Lifecycle lifecycle = new Lifecycle(getProxy().getPluginsFolder());
        getProxy().getPluginManager().registerCommand(this, new Command("pluginctl") {
            public void execute(CommandSender sender, String[] args) {
                if (sender != getProxy().getConsole()) return;
                try {
                    getLogger().info(lifecycle.execute(args));
                } catch (Exception | LinkageError e) {
                    getLogger().log(Level.WARNING, e.getMessage(), e);
                }
            }
        });
    }

    private final class Lifecycle extends Control<Plugin,PluginDescription> {
        final PluginManager manager = getProxy().getPluginManager();
        Lifecycle(File directory) { super(directory); }
        File source(Plugin plugin) { return plugin.getFile(); }
        String name(Plugin plugin) { return plugin.getDescription().getName(); }
        Plugin find(String name) {
            for (Plugin p : manager.getPlugins()) if (name(p).equalsIgnoreCase(name)) return p;
            return null;
        }

        PluginDescription inspect(File file, Plugin old) throws Exception {
            PluginDescription d;
            try (JarFile jar = new JarFile(file)) {
                var entry = jar.getJarEntry("bungee.yml");
                if (entry == null) entry = jar.getJarEntry("plugin.yml");
                require(entry != null, "Missing descriptor");
                var yaml = (Yaml) field(PluginManager.class, manager, "yaml");
                try (var stream = jar.getInputStream(entry)) {
                    d = yaml.loadAs(stream, PluginDescription.class);
                }
            }
            d.setFile(file);
            verify(file, d.getName(), d.getMain());
            require(find(d.getName()) == old && (old == null || name(old).equals(d.getName())),
                    "Name mismatch or already loaded");
            require(d.getLibraries().isEmpty(), "External libraries require restart");
            for (String dep : d.getDepends())
                require(manager.getPlugin(dep) != null && manager.getPlugin(dep) != old, "Missing dependency " + dep);
            return d;
        }

        Set<?> loaders(Class<?> type) throws Exception {
            require(type.getName().equals("net.md_5.bungee.api.plugin.PluginClassloader"),
                    "Unsupported class loader");
            return (Set<?>) field(type, null, "allLoaders");
        }

        @SuppressWarnings("unchecked")
        Map<String,Plugin> plugins() throws Exception {
            return (Map<String,Plugin>) field(PluginManager.class, manager, "plugins");
        }

        void unload(Plugin plugin) throws Exception {
            require(plugin.getDescription().getLibraries().isEmpty(), "External libraries require restart");
            for (Plugin other : manager.getPlugins()) {
                if (other == plugin) continue;
                var d = other.getDescription();
                require(!contains(d.getDepends(), name(plugin)) && !contains(d.getSoftDepends(), name(plugin)),
                        "Unload dependent first: " + name(other));
            }
            detach(plugin);
        }

        void detach(Plugin plugin) throws Exception {
            var loader = (URLClassLoader) plugin.getClass().getClassLoader();
            var all = loaders(loader.getClass());
            var registry = plugins();
            try {
                plugin.onDisable();
            } finally {
                getProxy().getScheduler().cancel(plugin);
                manager.unregisterListeners(plugin);
                manager.unregisterCommands(plugin);
                var service = (ExecutorService) field(Plugin.class, plugin, "service");
                if (service != null) service.shutdownNow();
                registry.remove(name(plugin), plugin);
                all.remove(loader);
                loader.close();
                dependencies(manager, name(plugin), null, null);
            }
        }

        Plugin load(File file, PluginDescription d) throws Exception {
            var type = Class.forName("net.md_5.bungee.api.plugin.PluginClassloader");
            var all = loaders(type);
            var constructor = type.getDeclaredConstructor(ProxyServer.class, PluginDescription.class,
                    File.class, ClassLoader.class, ClassLoader.class);
            constructor.setAccessible(true);
            var loader = (URLClassLoader) constructor.newInstance(getProxy(), d, file,
                    manager.getClass().getClassLoader(), null);
            Plugin plugin = null;
            try {
                var main = loader.loadClass(d.getMain());
                require(main.getClassLoader() == loader, "Main class already provided elsewhere");
                plugin = main.asSubclass(Plugin.class).getDeclaredConstructor().newInstance();
                plugins().put(d.getName(), plugin);
                dependencies(manager, d.getName(), d.getDepends(), d.getSoftDepends());
                plugin.onLoad();
                plugin.onEnable();
                return plugin;
            } catch (Throwable failure) {
                if (plugin != null) detach(plugin);
                else {
                    all.remove(loader);
                    loader.close();
                }
                throw new IllegalStateException("Plugin startup failed", failure);
            }
        }
    }
}
