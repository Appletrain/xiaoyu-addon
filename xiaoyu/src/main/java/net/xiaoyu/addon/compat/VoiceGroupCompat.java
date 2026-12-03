package net.xiaoyu.addon.compat;

import net.minecraft.server.level.ServerPlayer;

/**
 * 语音群组兼容层（用反射，避免语音模组缺席时类加载失败）。
 *
 * <h2>为什么需要</h2>
 * SRE 会把「旁观者」塞进一个 hidden 群组 {@code Train Spectators}（死亡玩家频道）。
 * Simple Voice Chat 的**群组音频是替代距离音频的**：进了组以后，你的声音只发给组内，
 * 旁边的活人（包括被附身的宿主）**听不到**你。
 *
 * <p>附身中的太渊现在是真的旁观者，哪怕我们已经让 `GameUtils.isPlayerSpectator` 返回 false，
 * 只要之前进过一次组（或者别的模组/指令把他拉进去），语音就还是走组内。
 * 所以附身时主动把他从组里踢回默认（= 距离语音），并周期性兜底一次。
 */
public final class VoiceGroupCompat {

    private static final String PLUGIN = "io.wifi.starrailexpress.compat.TrainVoicePlugin";

    private VoiceGroupCompat() {
    }

    /** 让玩家离开当前语音群组，回到默认的距离语音。语音模组缺席时静默跳过。 */
    public static void leaveGroup(ServerPlayer player) {
        if (player == null) {
            return;
        }
        try {
            Class<?> plugin = Class.forName(PLUGIN);
            Object missing = plugin.getMethod("isVoiceChatMissing").invoke(null);
            if (Boolean.TRUE.equals(missing)) {
                return;
            }
            plugin.getMethod("resetPlayer", java.util.UUID.class).invoke(null, player.getUUID());
        } catch (Throwable ignored) {
            // 语音模组不在、版本不匹配都无所谓：没有语音就没有这个 bug
        }
    }
}
