package top.luotiany1.mcqq.crossplay;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Adapts the shared display/consent protocol to the selected renderer. Game thread only. */
final class VanillaDisplay<P> {
    private static final String PREFIX = "vanillamaster:display:";
    private final GalTrust<P> trust;
    private final Consumer<byte[]> output;
    private long revision, nextSend, rawUntil;
    private String mode = "", panel = "", offer;
    private boolean batch, manage;
    private int preview;

    VanillaDisplay(GalApi<P> api, Consumer<byte[]> output) {
        this.trust = new GalTrust<>(api);
        this.output = output;
    }

    void begin(P peer, String address, Path decisions) {
        reset();
        trust.begin(peer, address, decisions);
    }

    void reset() {
        trust.clear();
        mode = panel = "";
        offer = null;
        manage = false;
        preview = 0;
        nextSend = rawUntil = 0;
        revision++;
    }

    void raw(byte[] bytes) {
        // Give ordinary interactive UI its full lifetime before refreshing the display HUD.
        try {
            JsonObject value = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
            int ttl = value.has("ttl_ms") ? value.get("ttl_ms").getAsInt() : 5000;
            if (ttl < 100 || ttl > 30000) return;
            rawUntil = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(ttl);
            output.accept(bytes);
        } catch (RuntimeException invalid) { }
    }

    boolean reply(byte[] bytes) {
        JsonObject value;
        String id;
        try {
            value = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
            id = value.get("id").getAsString();
        } catch (RuntimeException invalid) { return false; }
        if (!id.startsWith(PREFIX)) return false;
        if (!id.equals(panel) || System.nanoTime() - rawUntil < 0) return true;
        try {
            String control = value.get("control").getAsString();
            if ("hud".equals(mode) && "manage".equals(control)) manage = true;
            else if ("manage".equals(mode)) {
                if ("revoke".equals(control)) trust.revoke();
                else if (!"keep".equals(control)) return true;
                manage = false;
            } else if (offer != null && offer.equals(batch ? trust.batchOffer() : trust.pending())) {
                if (batch && ("previous".equals(control) || "next".equals(control))) {
                    preview = Math.max(0, Math.min(trust.batchClasses(offer).size() - 1,
                            preview + ("next".equals(control) ? 1 : -1)));
                    nextSend = 0;
                    return true;
                }
                if (!List.of("reject", "once", "remember").contains(control)) return true;
                boolean allow = !"reject".equals(control), save = "remember".equals(control);
                if (batch) trust.decideBatch(offer, allow, save);
                else trust.decide(offer, allow, save);
            } else return true;
            mode = "";
            nextSend = 0;
        } catch (RuntimeException invalid) { }
        return true;
    }

    void tick() {
        long now = System.nanoTime();
        if (now - rawUntil < 0 || nextSend != 0 && now - nextSend < 0) return;
        String candidate = trust.batchOffer();
        boolean isBatch = candidate != null;
        if (candidate == null) candidate = trust.pending();
        String nextMode = candidate != null ? "consent" : manage ? "manage" : "hud";
        if (!nextMode.equals(mode) || !java.util.Objects.equals(candidate, offer)) {
            mode = nextMode;
            offer = candidate;
            batch = isBatch;
            preview = 0;
            panel = PREFIX + (++revision);
        }
        JsonObject model = new JsonObject();
        model.addProperty("id", panel);
        model.addProperty("width", 640);
        model.addProperty("height", 500);
        model.addProperty("ttl_ms", 1500);
        model.addProperty("interactive", !"hud".equals(mode));
        JsonArray items = new JsonArray();
        if ("consent".equals(mode)) {
            model.addProperty("title", batch ? "是否允许整批显示扩展？" : "是否信任此服务器的显示扩展？");
            text(items, 30, offer.substring(0, Math.min(offer.length(), 70)));
            if (batch) {
                List<String> names = trust.batchClasses(offer);
                text(items, 55, (preview + 1) + " / " + names.size() + "  " + names.get(preview));
                String[] lines = trust.batchListing(offer, preview).split("\n");
                for (int i = 0; i < Math.min(lines.length, 13); i++) text(items, 80 + i * 22,
                        lines[i].substring(0, Math.min(lines[i].length(), 180)));
                button(items, "previous", "上一个", 12, 390, 120);
                button(items, "next", "下一个", 144, 390, 120);
            }
            button(items, "reject", "拒绝", 12, 440, 180);
            button(items, "once", "仅本次", 216, 440, 180);
            button(items, "remember", "记住信任", 420, 440, 200);
        } else if ("manage".equals(mode)) {
            model.addProperty("title", "管理服务器扩展");
            model.addProperty("height", 160);
            text(items, 40, "撤销后重新连接服务器，可再次选择是否允许显示扩展。");
            button(items, "revoke", "撤销权限并清除记录", 12, 100, 300);
            button(items, "keep", "保留", 330, 100, 280);
        } else {
            model.addProperty("title", "服务器显示扩展");
            List<JsonObject> rows = new ArrayList<>();
            trust.draw((label, rgb, value, maximum) -> {
                if (rows.size() >= 16) return;
                JsonObject row = item("progress", label + "  " + value + " / " + maximum,
                        12, 30 + rows.size() * 24, 390, 22);
                row.addProperty("rgb", rgb);
                row.addProperty("value", value);
                row.addProperty("maximum", maximum);
                rows.add(row);
            });
            if (rows.isEmpty()) {
                if (!trust.hasOffers()) return;
                text(items, 35, "等待服务器状态");
            } else for (JsonObject row : rows) items.add(row);
            int controls = 60 + rows.size() * 24;
            model.addProperty("width", 420);
            model.addProperty("height", controls + 44);
            button(items, "manage", "显示权限", 12, controls, 180);
        }
        model.add("items", items);
        byte[] bytes = model.toString().getBytes(StandardCharsets.UTF_8);
        if (bytes.length <= 16384) output.accept(bytes);
        nextSend = now + TimeUnit.MILLISECONDS.toNanos(500);
    }

    private static JsonObject item(String type, String text, int x, int y, int width, int height) {
        JsonObject item = new JsonObject();
        item.addProperty("type", type);
        item.addProperty("text", text);
        item.addProperty("x", x);
        item.addProperty("y", y);
        item.addProperty("width", width);
        item.addProperty("height", height);
        return item;
    }
    private static void text(JsonArray items, int y, String text) { items.add(item("text", text, 12, y, 610, 22)); }
    private static void button(JsonArray items, String id, String text, int x, int y, int width) {
        JsonObject button = item("button", text, x, y, width, 32);
        button.addProperty("id", id);
        items.add(button);
    }
}
