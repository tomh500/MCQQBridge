package top.luotiany1.dimensions;

/** Policy shared by the command, menu callbacks and the world boundary. */
record SpaceAccess(boolean use, boolean admin) {
    static final String DENY_PLAY = "shenggala.dimensions.deny.play";
    static final String DENY_DEBUG = "shenggala.dimensions.deny.debug";
    static final String ADMIN = "shenggala.dimensions.admin";

    static SpaceAccess fromPermissions(boolean denyPlay, boolean denyDebug, boolean admin) {
        return new SpaceAccess(!denyPlay, admin && !denyDebug);
    }

    boolean privileged() {
        return use && admin;
    }

    boolean canTravel(boolean restrictedTarget, boolean sameWorld, boolean authorizedLaunch) {
        return !restrictedTarget || use && (sameWorld || authorizedLaunch || admin);
    }

    static boolean restricted(String name, boolean lunarGenerator) {
        return lunarGenerator || name.startsWith("shenggala_lunar_");
    }
}
