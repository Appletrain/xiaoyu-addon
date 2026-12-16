package net.xiaoyu.addon.role.behavior;

final class BloodRules {
    private BloodRules() {}

    /** 回调可能在恢复玩家之后才抛错，因此用复活后的实际状态结算。 */
    static boolean settle(int cost, java.util.function.IntConsumer changeBalance, Runnable revive,
                          java.util.function.BooleanSupplier active,
                          java.util.function.Consumer<RuntimeException> report) {
        changeBalance.accept(-cost);
        try {
            revive.run();
        } catch (RuntimeException failure) {
            report.accept(failure);
        }
        if (active.getAsBoolean()) return true;
        changeBalance.accept(cost);
        return false;
    }

    // 休息区允许冒险模式，临时旁观又可能仍在对局中，两者都不能只看游戏模式。
    static boolean eligible(boolean died, boolean eliminated, boolean spectator, boolean resting) {
        return died && eliminated && (spectator || resting);
    }
}
