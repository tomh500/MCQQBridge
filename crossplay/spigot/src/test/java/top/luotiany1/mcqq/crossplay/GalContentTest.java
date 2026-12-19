package top.luotiany1.mcqq.crossplay;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

public final class GalContentTest {
    public static void main(String[] args) throws Exception {
        byte[] catalog = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(args[0]));
        for (int mode = 0; mode < 5; mode++) {
            AtomicReference<GalEndpoint<String>> client = new AtomicReference<>();
            GalEndpoint<String> server = new GalEndpoint<>(false, (peer, data) -> client.get().receive(peer, data),
                    error -> {throw error;});
            GalContent<String> content = new GalContent<>(server);
            content.onReadyPages(Arrays.asList(catalog, new byte[]{42}), catalog, new byte[]{1}, "peer"::equals);
            GalEndpoint<String> peer = new GalEndpoint<>(true, server::receive, error -> {throw error;});
            client.set(peer);
            AtomicReference<byte[]> sent = new AtomicReference<>();
            if (mode > 0) peer.onEvent(GalContent.CATALOG, (p, bytes) -> sent.set(bytes));
            if (mode == 2) peer.onEvent(GalContent.COMPRESSED, (p, bytes) -> sent.set(bytes));
            var pages = new java.util.ArrayList<byte[]>();
            if (mode >= 3) peer.onEvent(GalContent.PAGES, (p, bytes) -> pages.add(bytes));
            if (mode == 3) {
                server.filterOutbound(action -> !GalSdk.extensionAction(action));
                peer.onEvent(GalContent.STATUS, (p, data) -> {throw new AssertionError();});
                peer.onRequest(GalSdk.PROFILE, (p, data) -> new byte[0]);
                peer.onRequest("mastergal:world", (p, data) -> new byte[0]);
            }
            peer.begin("peer");
            if (pages.size() != (mode == 4 ? 2 : 0)) throw new AssertionError("Page negotiation");
            if (mode == 4) {
                if (sent.get() != null) throw new AssertionError("Duplicate catalog");
                for (int index = 0; index < 2; index++) {
                    try (var in = new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(pages.get(index)))) {
                        if (!Arrays.equals(in.readAllBytes(), index == 0 ? catalog : new byte[]{42}))
                            throw new AssertionError("Unexpected page");
                    }
                }
            }
            if (mode == 3 && (sent.get() != null || server.canRequest("peer", GalSdk.PROFILE)
                    || !server.canRequest("peer", "mastergal:world"))) throw new AssertionError("SDK off");
            var profile = GalSdk.parse("forge|26.3|66.1.9|BROWSER,MENU,JEI".getBytes(),
                    java.util.EnumSet.of(GalSdk.Capability.CATALOG));
            if (!profile.supports(GalSdk.Capability.BROWSER) || profile.supports(GalSdk.Capability.MENU))
                throw new AssertionError("Profile cannot grant wire capabilities");
            if (mode == 0 && sent.get() != null) throw new AssertionError();
            if (mode == 1 && !Arrays.equals(sent.get(), new byte[]{1})) throw new AssertionError();
            if (mode == 2) {
                try (var in = new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(sent.get()))) {
                    if (!Arrays.equals(in.readAllBytes(), catalog)) throw new AssertionError();
                }
            }
            if (content.status("peer", () -> {throw new AssertionError();})) throw new AssertionError();
            server.close("peer");
            if (server.isReady("peer")) throw new AssertionError();
        }
        System.out.println("PASS absent, catalog-only, compressed capabilities, lazy fallback and shutdown");
    }
}
