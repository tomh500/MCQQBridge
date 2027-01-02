package top.luotiany1.galhub;

import java.util.*;

final class Rules {
    static boolean mcGroupText(String text) {
        return !text.trim().isEmpty() && !text.trim().startsWith("/") && text.length()<=2000
            && text.chars().noneMatch(c->c<32);
    }
    static String bwRoute(String raw) {
        switch(raw.toLowerCase(Locale.ROOT).trim()) {
            case "game": return "bedwars";
            case "bwplay-solo": return "bedwars Solo";
            case "bwplay-doubles": return "bedwars Double";
            case "bwplay-3v3v3v3": return "bedwars 3v3v3v3";
            case "bwplay-4v4v4v4": return "bedwars 4v4v4v4";
            case "bwplay-4v4": return "bedwars 4v4";
            case "bwscp": return "shop";
            case "bwscp1": return "collectibles";
            case "bwsign": return "sign";
            case "bwquests": return "rewards";
            default: return null;
        }
    }
    static String normalizeMenu(String line) {
        int space=line.indexOf(' ');
        String command=space<0 ? line : line.substring(0,space);
        if (command.equalsIgnoreCase("/cd") || command.equalsIgnoreCase("/menu")
                || command.equalsIgnoreCase("/lobbymenu")) {
            String args=space<0 ? "" : line.substring(space+1).trim();
            return args.isEmpty() ? "/cd" : "/cd "+args;
        }
        return line;
    }
    static final String[] CHAT_MODES={"全部","游戏内","当前子服","关闭公共聊天"};
    static final int PAGE_SIZE = 10;
    static final int BODY_LIMIT = 180;

    static boolean bareRequest(String command) {
        return "/tpa".equalsIgnoreCase(command.trim()) || "/tpb".equalsIgnoreCase(command.trim());
    }

    static String texture(String label, String material) {
        return "textures/ui/galhub/" + icon(label, material) + ".png";
    }

    // Menu labels are constants, except for validated usernames on PAPER buttons.
    // Never interpolate user-provided text into resource paths.
    private static String icon(String label, String material) {
        if (label.startsWith("聊天接收")) return "chat";
        if (label.startsWith("第零公理")) return "orbit";
        if (label.equals("战斗模式") || label.startsWith("战斗模式 · ")) return "combat";
        if (label.contains("滤网") || label.contains("净化")) return "filter";
        if (label.contains("水壶") || label.equals("取水与容器")) return "canteen";
        switch (label) {
            case "模组玩法": return "mods";
            case "重新请求资源包": return "pack";
            case "前往生存服": return "server";
            case "星系探索": return "orbit";
            case "航行终端": return "rocket";
            case "穿戴装备": return "helmet";
            case "检查氧气": return "oxygen";
            case "解锁配方": return "star";
            case "切换服务器": case "生存服": return "server";
            case "大厅": case "回家": case "设置家": case "返回出生点": return "home";
            case "传送与家": case "前往玩家": case "邀请玩家": case "拒绝并分享坐标":
            case "返回上次位置": case "查看地标": return "travel";
            case "自动选菜单": case "原生菜单": case "显示设置": case "小游戏管理": return "settings";
            case "我的设备": return "device";
            case "Java 战斗": case "触屏战斗": return "combat";
            case "击杀广播": return "chat";
            case "下一页": case "下一段": return "next";
            case "搜索玩家": case "清除搜索": return "search";
            case "输入收件人": return "write";
            case "按编号删除": case "清空邮箱": return "delete";
            case "确认发送": case "确认": case "同意请求": return "check";
            default:
                switch (material) {
                    case "PAPER": return "player";
                    case "FEATHER": return "write";
                    case "BOOK": return "mail";
                    case "BARRIER": return "close";
                    case "ARROW": return "back";
                    case "BONE": return "pet";
                    case "TNT": case "IRON_SWORD": return "game";
                    case "GLASS_BOTTLE": return "water";
                    default: return "star";
                }
        }
    }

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
