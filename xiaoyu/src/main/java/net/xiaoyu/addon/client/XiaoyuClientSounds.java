package net.xiaoyu.addon.client;

import io.wifi.starrailexpress.api.data.RoleData;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.role.state.ChanghongXianRoleData;
import net.xiaoyu.addon.sound.AddonSounds;

/**
 * 【日月转轮】转动期间的计时音效 —— **只有使用者自己听得见**（用户要求）。
 *
 * 为什么放在客户端：这个音是"给自己听的节拍"，客户端本地循环播放天然就是"只有自己听得见"，
 * 也不会每 1.4 秒发一次声音包（服务端 {@code playSound} 每次都要向所有玩家发包）。
 *
 * 触发条件与 HUD 时钟完全一致：本地玩家的 {@link ChanghongXianRoleData#isMoonSunWindowActive()} 为真
 * （该数据由源 Mod 的 RoleData 自动同步到客户端）。窗口结束/中断时立刻停止，不会拖到下一局。
 */
public final class XiaoyuClientSounds {

    /** 计时音重复间隔（tick）—— 与音效本身长度（1.60 秒 ≈ 32 tick）接近，听起来是连续的"滴答" */
    private static final int REPEAT_INTERVAL_TICKS = 28;

    /** 播放音量：音效文件本身已经在 -20 LUFS 归一化过，这里给 1.0 即"正常不吵" */
    private static final float TICK_VOLUME = 1.0F;

    /** 音高 */
    private static final float TICK_PITCH = 1.0F;

    private static int cooldownTicks = 0;
    private static boolean wasActive = false;

    private XiaoyuClientSounds() {
    }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(XiaoyuClientSounds::tick);
        XiaoyuAddon.LOGGER.info("[xiaoyu] 客户端音效注册完成: 日月转轮计时音（仅自己可听）");
    }

    private static void tick(Minecraft client) {
        if (client.player == null || client.level == null) {
            reset();
            return;
        }

        ChanghongXianRoleData data = RoleData.getNullable(ChanghongXianRoleData.class, client.player);
        boolean active = data != null && data.isMoonSunWindowActive();
        if (!active) {
            reset();
            return;
        }

        if (!wasActive) {
            // 窗口刚开始：立即响一声，之后按间隔循环
            wasActive = true;
            cooldownTicks = 0;
        }

        if (cooldownTicks > 0) {
            cooldownTicks--;
            return;
        }

        client.getSoundManager().play(SimpleSoundInstance.forUI(AddonSounds.MOON_SUN_TICK, TICK_PITCH, TICK_VOLUME));
        cooldownTicks = REPEAT_INTERVAL_TICKS;
    }

    private static void reset() {
        wasActive = false;
        cooldownTicks = 0;
    }
}
