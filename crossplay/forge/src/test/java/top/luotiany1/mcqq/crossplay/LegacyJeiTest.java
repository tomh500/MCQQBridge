package top.luotiany1.mcqq.crossplay;

import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.zip.GZIPOutputStream;
import mezz.jei.api.recipe.IFocus;
import top.luotiany1.mcqq.crossplay.LegacyCatalog.Entry;

public final class LegacyJeiTest {
    private static byte[] gzip(String text) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream zip = new GZIPOutputStream(out)) {
            zip.write(text.replace('\'', '"').getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }

    private static void require(boolean result) {
        if (!result) throw new AssertionError();
    }

    private static IFocus<Entry> focus(Entry item, IFocus.Mode mode) {
        return new IFocus<Entry>() {
            public Entry getValue() { return item; }
            public Mode getMode() { return mode; }
        };
    }

    @SuppressWarnings("unchecked")
    private static void transferGate() {
        LegacyCatalogPages pages = new LegacyCatalogPages();
        List<BiConsumer<String, byte[]>> offers = new ArrayList<>();
        List<Consumer<Boolean>> decisions = new ArrayList<>();
        List<byte[]> requests = new ArrayList<>();
        GalApi<String> api = (GalApi<String>) Proxy.newProxyInstance(GalApi.class.getClassLoader(),
                new Class<?>[]{GalApi.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "onEvent":
                            if ("mastergal:catalog_offer_v1".equals(args[0]))
                                offers.add((BiConsumer<String, byte[]>) args[1]);
                            return null;
                        case "canRequest": return true;
                        case "request":
                            requests.add((byte[]) args[2]);
                            return new CompletableFuture<byte[]>();
                        default: throw new AssertionError(method);
                    }
                });
        int size = 1024 * 1024 + 1;
        pages.register(api, data -> { throw new AssertionError(); }, (ns, bytes, answer) -> {
            require("demo".equals(ns) && size == bytes);
            decisions.add(answer);
        });
        byte[] offer = ByteBuffer.allocate(12).putInt(42).putInt(size).put("demo".getBytes(StandardCharsets.US_ASCII)).array();
        offers.get(0).accept("server", offer);
        require(requests.isEmpty() && pages.awaiting("demo"));
        decisions.get(0).accept(false);
        require(requests.isEmpty() && !pages.awaiting("demo"));
        offers.get(0).accept("server", offer);
        pages.clear();
        offers.get(0).accept("server", offer);
        decisions.get(1).accept(true);
        require(requests.isEmpty());
        decisions.get(2).accept(true);
        decisions.get(2).accept(true);
        require(requests.size() == 1 && !pages.awaiting("demo"));
    }

    private static void consent() {
        List<Boolean> decisions = new ArrayList<>();
        LegacyCatalogConsent.Request accepted = new LegacyCatalogConsent.Request("demo", 100000, decisions::add);
        accepted.answer(true);
        accepted.answer(false);
        LegacyCatalogConsent.Request denied = new LegacyCatalogConsent.Request("demo", 100000, decisions::add);
        denied.answer(false);
        denied.answer(true);
        LegacyCatalogConsent.Request disconnected = new LegacyCatalogConsent.Request("demo", 100000, decisions::add);
        disconnected.cancel();
        disconnected.answer(true);
        LegacyCatalogConsent.Request expired = new LegacyCatalogConsent.Request("demo", 100000, decisions::add,
                System.nanoTime() - 1);
        expired.answer(true);
        require(decisions.equals(java.util.Arrays.asList(true, false, false)));
    }

    public static void main(String[] args) throws Exception {
        transferGate();
        consent();
        String first = "{'id':'demo:first','name':'First','item':'minecraft:paper'}";
        String second = first.replace("first", "second").replace("First", "Second");
        String prefix = "{'namespace':'demo','version':1,'pages':2,'page':";
        String recipe = "{'id':'demo:mix','label':'Mix','inputs':[[],[],[],[],[" + first
                + ",{'item':'minecraft:stone'}],[],[],[],[]],'output':" + second + "}";
        LegacyCatalogPages pages = new LegacyCatalogPages();
        List<LegacyCatalog> out = new ArrayList<>();
        pages.receive(gzip(prefix + "0,'items':[" + first + "],'recipes':[]}"), true, true,
                data -> out.add(new LegacyCatalog(data)));
        require(out.isEmpty());
        String frame = prefix + "1,'items':[" + second + "],'recipes':[" + recipe + "]}";
        pages.receive(gzip(frame), true, true, data -> out.add(new LegacyCatalog(data)));
        LegacyCatalog catalog = out.get(0);
        Entry a = catalog.items.get(0), b = catalog.items.get(1);
        LegacyJei.Icons icons = new LegacyJei.Icons();
        require(!icons.getUniqueId(a).equals(icons.getUniqueId(b)));
        require(icons.getMatch(catalog.items, b) == b);
        require(icons.getDisplayName(a).equals("First"));
        LegacyCatalog.Recipe mix = catalog.recipes.get(0);
        require(mix.inputs.size() == 9 && mix.inputs.get(4).size() == 2);
        require(mix.matches("minecraft:stone", true) && !mix.matches("minecraft:paper", true));
        LegacyJei.Session session = new LegacyJei.Session();
        LegacyJei.Session.catalogs.put("demo", catalog);
        require(session.getRecipeCategoryUids(focus(a, IFocus.Mode.INPUT)).size() == 1);
        require(session.getRecipeCategoryUids(focus(a, IFocus.Mode.OUTPUT)).isEmpty());
        require(session.getRecipeCategoryUids(focus(b, IFocus.Mode.OUTPUT)).size() == 1);
        LegacyJei.Session.catalogs.clear();
        require(session.getRecipeCategoryUids(focus(b, IFocus.Mode.OUTPUT)).isEmpty());
        for (String bad : new String[]{frame.replace("demo:first", "other:first"),
                frame.replace("'inputs':[", "'inputs':[[],"), frame.replace("demo:mix", "minecraft:mix")}) {
            try {
                new LegacyCatalog(new JsonParser().parse(bad).getAsJsonObject());
                throw new AssertionError("Invalid catalog accepted");
            } catch (IllegalArgumentException expected) {}
        }
    }
}
