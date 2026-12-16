package top.luotiany1.dimensions;

import java.util.Locale;

/** Policy shared by the command, menu callbacks and the world boundary. */
record SpaceAccess(boolean use, boolean admin) {
    static final String USE = "shenggala.dimensions.use";
    static final String ADMIN = "shenggala.dimensions.admin";

    boolean privileged() {
        return use && admin;
    }

    boolean command(String action, boolean inLunarWorld) {
        return switch (action.toLowerCase(Locale.ROOT)) {
            case "return" -> use || inLunarWorld;
            case "give", "enter", "mine" -> privileged();
            default -> use;
        };
    }

    boolean canTravel(boolean restrictedTarget, boolean sameWorld, boolean authorizedLaunch) {
        return !restrictedTarget || use && (sameWorld || authorizedLaunch || admin);
    }

    static boolean restricted(String name, boolean lunarGenerator) {
        return lunarGenerator || name.startsWith("shenggala_lunar_");
    }
}
