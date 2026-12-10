package com.sifat.sboost;

/**
 * Game Mode state machine (pure, unit-tested; shell watcher mirrors
 * this in sb_game_decide in common.sh).
 */
public final class GameMode {
    private GameMode() {}

    /**
     * @return enter|exit|stay|none
     * enter: foreground is a listed game and Game Mode not yet active
     *        (or a different game took foreground)
     * exit:  Game Mode active but foreground is no longer a game,
     *        or the feature was turned off / safe mode
     * stay:  same game still foreground
     * none:  nothing to do
     */
    public static String decide(boolean enabled, boolean safeMode,
            boolean fgIsGame, String activePkg, String fgPkg) {
        boolean active = activePkg != null && !activePkg.isEmpty();
        if (!enabled || safeMode || !fgIsGame) {
            return active ? "exit" : "none";
        }
        if (!active) return "enter";
        return activePkg.equals(fgPkg) ? "stay" : "enter";
    }

    /** Heads-up setting restore value: null previous = delete setting. */
    public static String headsUpRestoreCommand(String previous) {
        if (previous == null || previous.trim().isEmpty()
                || "null".equals(previous.trim())) {
            return "settings delete global heads_up_notifications_enabled";
        }
        String v = previous.trim();
        if (v.equals("0") || v.equals("1")) {
            return "settings put global heads_up_notifications_enabled " + v;
        }
        return "settings delete global heads_up_notifications_enabled";
    }
}
