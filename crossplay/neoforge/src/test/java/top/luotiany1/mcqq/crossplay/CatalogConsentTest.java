package top.luotiany1.mcqq.crossplay;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** Exercises the session checks without creating a Minecraft window or network connection. */
public final class CatalogConsentTest {
    public static void main(String[] args) {
        var pending = new LinkedHashMap<String, ServerContent.Offer>();
        var replies = new ArrayList<Boolean>();
        var peer = new Object();
        var first = new ServerContent.Offer("one.example", "parts", 123456, peer, replies::add);
        var second = new ServerContent.Offer("one.example", "parts", 456789, peer, replies::add);
        pending.put("parts", first);
        first.decide(pending, new Object(), "one.example", true);
        first.decide(pending, peer, "two.example", true);
        if (!replies.isEmpty() || !first.current(pending, peer, "one.example")) throw new AssertionError("session");
        pending.put("parts", second);
        first.decide(pending, peer, "one.example", true);
        second.decide(pending, peer, "one.example", false);
        second.decide(pending, peer, "one.example", true);
        if (!pending.isEmpty() || !replies.equals(List.of(false))) throw new AssertionError("stale or duplicate reply");
        pending.put("parts", first);
        pending.clear();
        first.decide(pending, peer, "one.example", true);
        pending.put("parts", second);
        second.decide(pending, peer, "one.example", true);
        if (!replies.equals(List.of(false, true))) throw new AssertionError("reset or approval");
        System.out.println("PASS catalog consent, same-address reconnect, replacement and one-shot decisions");
    }
}
