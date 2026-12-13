package top.luotiany1.galhub;

import java.util.*;

final class Rules {
    static final int PAGE_SIZE = 10;
    static final int BODY_LIMIT = 180;

    static int lastPage(int count) {
        return Math.max(0, (count - 1) / PAGE_SIZE);
    }

    static boolean playerName(String s) {
        return s != null && s.matches("[.]?[a-zA-Z0-9_][a-zA-Z0-9_-]{0,31}");
    }

    static boolean number(String s) {
        return s != null && s.matches("[1-9][0-9]{0,5}");
    }

    static boolean message(String s) {
        return s != null && !s.trim().isEmpty() && s.length() <= BODY_LIMIT
            && s.codePoints().noneMatch(c -> Character.isISOControl(c) || c == 0x2028 || c == 0x2029
                || c == 0xa7 || Character.getType(c) == Character.SURROGATE);
    }

    static List<String> pages(String body) {
        List<String> chunks = new ArrayList<>();
        for (int n = 0; n < body.length();) {
            int end = body.offsetByCodePoints(n, Math.min(23, body.codePointCount(n, body.length())));
            chunks.add(body.substring(n, end));
            n = end;
        }
        return chunks;
    }

    static boolean visible(String name, boolean self, boolean canSee, String filter) {
        return !self && canSee && playerName(name)
            && name.toLowerCase(Locale.ROOT).contains(filter.toLowerCase(Locale.ROOT));
    }
}
