package top.luotiany1.mcqq;

import java.util.UUID;
import java.util.concurrent.*;
import net.essentialsx.api.v2.events.UserMailEvent;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.event.*;

final class EssentialsMailLimit implements Listener, AutoCloseable {
    private final SaidPlugin plugin;
    private final Storage storage;
    private final String prefix;
    private final int limit;
    private final CompletableFuture<Void> ready;

    EssentialsMailLimit(SaidPlugin plugin) {
        this.plugin = plugin;
        Storage configuredStorage = null;
        try { configuredStorage = Storage.mailQuota(plugin); }
        catch (Exception unavailable) { }
        storage = configuredStorage;
        prefix = plugin.getConfig().getString("mail-rate-limit.table-prefix", "mcqq_mail_rate_");
        limit = plugin.getConfig().getInt("mail-rate-limit.per-minute", 100);
        CompletableFuture<Void> initialization;
        try {
            if (limit < 1 || storage == null) throw new IllegalStateException("Mail quota storage or limit is invalid");
            initialization = storage.initializeMailQuota(prefix);
        } catch (RuntimeException unavailable) {
            initialization = new CompletableFuture<>();
            initialization.completeExceptionally(unavailable);
        }
        ready = initialization;
        ready.whenComplete((ignored, failure) -> {
            if (failure == null) plugin.getLogger().info("Network Essentials mail quota ready: " + limit + "/60s");
            else plugin.getLogger().severe("Network mail quota initialization failed; mail will be rejected");
        });
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    @Override public void close() {
        if (storage != null) try { storage.close(); }
        catch (Exception failure) { plugin.getLogger().warning("Mail quota storage shutdown failed"); }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void mail(UserMailEvent event) {
        String error;
        try {
            if (!ready.isDone()) throw new IllegalStateException("Mail quota is initializing");
            ready.join();
            // A slow database must not hold a game tick indefinitely. An uncertain reservation
            // consumes capacity conservatively and never causes an uncounted delivery.
            boolean allowed = storage.reserveMail(prefix, UUID.randomUUID(), limit).get(100, TimeUnit.MILLISECONDS);
            if (allowed) return;
            error = "全群服每滚动 60 秒最多发送 " + limit + " 封邮件，请稍后重试。";
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            error = "共享邮件计数不可用，请稍后重试。";
        } catch (ExecutionException | TimeoutException | RuntimeException unavailable) {
            plugin.getLogger().warning("Network mail quota unavailable: " + unavailable.getClass().getSimpleName());
            error = "共享邮件计数不可用，请稍后重试。";
        }
        event.setCancelled(true);
        UUID senderId = event.getMessage().getSenderUUID();
        String recipient = event.getRecipient().getName();
        String feedback = "§c发给 " + recipient + " 的邮件未送达。" + error;
        // Essentials' void mail API prints its own success response even after cancellation.
        // Send the actual delivery result after that response, including asynchronous API calls.
        Bukkit.getScheduler().runTask(plugin, () -> {
            CommandSender sender = senderId == null ? Bukkit.getConsoleSender() : Bukkit.getPlayer(senderId);
            if (sender != null) sender.sendMessage(feedback);
        });
    }
}
