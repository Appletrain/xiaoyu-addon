package net.xiaoyu.addon.mixin.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.client.TaiyuanClientSupport;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 太渊开启疯魔时，屏蔽源 Mod 的**疯魔背景循环音**（{@code ambient.psycho_drone}）。
 *
 * <h2>为什么需要 Mixin</h2>
 * 那个 drone 是源 Mod 通过
 * {@code AmbienceUtil.registerBackgroundAmbience(new BackgroundAmbience(
 *      TMMSounds.AMBIENT_PSYCHO_DRONE, player -> gameComponent.isPsychoActive(), 20))}
 * 注册的（{@code SREClient:438-440}），判定条件是**全场**计数
 * {@code psychosActive > 0}，不区分是谁在疯魔，所以没有现成的开关。
 *
 * <p>用户 2026-10-21 定案：太渊的疯魔改用专属音效（{@code taiyuan_frenzy}），
 * 因此**在自己是太渊且正在疯魔**时把这个 drone 静音，避免两个声音叠在一起。
 *
 * <p>只拦 {@code SoundManager#play} 里路径为 {@code ambient.psycho_drone} 的那一条，
 * 其它声音、其它角色的疯魔**完全不受影响**。
 */
@Mixin(SoundManager.class)
public abstract class MutePsychoDroneMixin {

    /** 源 Mod 的疯魔背景音路径（{@code TMMSounds.AMBIENT_PSYCHO_DRONE} = starrailexpress:ambient.psycho_drone）。 */
    private static final String PSYCHO_DRONE_PATH = "ambient.psycho_drone";

    /** 只在第一次静音时打日志，避免每 tick 刷屏。 */
    private static boolean mutedLogged = false;

    @Inject(method = "play", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$mutePsychoDrone(SoundInstance sound, CallbackInfo ci) {
        if (sound == null) {
            return;
        }
        ResourceLocation id = sound.getLocation();
        if (id == null || !PSYCHO_DRONE_PATH.equals(id.getPath())) {
            return;
        }
        LocalPlayer self = Minecraft.getInstance().player;
        if (self == null) {
            return;
        }
        // 只有「自己是太渊」时才静音：其它角色抽到疯魔仍然听得到原来的 drone
        if (!TaiyuanClientSupport.isLocalPlayerTaiyuan()) {
            return;
        }
        try {
            var psycho = io.wifi.starrailexpress.cca.SREPlayerPsychoComponent.KEY.get(self);
            if (psycho != null && psycho.getPsychoTicks() > 0) {
                ci.cancel();
                // 只打一次，避免刷屏
                if (!mutedLogged) {
                    mutedLogged = true;
                    net.xiaoyu.addon.XiaoyuAddon.LOGGER.info(
                            "[太渊上卿] 已屏蔽源 Mod 的疯魔背景音（ambient.psycho_drone）");
                }
            }
        } catch (Throwable ignored) {
            // 组件不可用就保持原样（宁可多一段 drone，也不要崩客户端）
        }
    }
}
