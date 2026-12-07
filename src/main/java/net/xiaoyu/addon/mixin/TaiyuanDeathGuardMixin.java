package net.xiaoyu.addon.mixin;

import io.wifi.starrailexpress.cca.SREArmorPlayerComponent;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.cca.SREPlayerPsychoComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.role.behavior.TaiyuanMechanics;
import net.xiaoyu.addon.role.state.TaiyuanRoleData;
import net.xiaoyu.addon.role.catalog.TaiyuanRoles;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 兜底：**任何路径**导致的阵亡，太渊都会转成游魂（而不是直接死）。
 *
 * <h2>为什么需要它</h2>
 * 用户 2026-10-22 实测：不附身时被"伤害 / 阵亡"打死却**没有**变成游魂。
 * 服务端日志显示那次击杀来自**外部插件/决斗系统**（{@code ACHENGSENG was killed
 * while fighting ...}），它直接走 {@code player.die(...)}，
 * **完全绕开**了 {@code GameUtils.killPlayer} 与
 * {@code AllowPlayerDeath*} 事件 —— 我们在事件里写的拦截根本没被调用。
 *
 * <p>所以在 {@link ServerPlayer#die(DamageSource)} 处再拦一道：
 * <ul>
 * <li>有护盾 → 取消死亡并扣掉一层护盾（对应"第一下打护盾"）；</li>
 * <li>没护盾 → 取消死亡并转游魂（对应"第二下才变游魂"）；</li>
 * <li>真死亡流程（{@code REAL_DEATH}）/ 已不是太渊 → 放行。</li>
 * </ul>
 *
 * <p>⚠️ 走正常 {@code killPlayer} 的死亡**不会**走到这里（事件里已经提前取消并转换），
 * 所以不会出现"转两次"的问题；本方法只处理被绕过的那些死法。
 */
@Mixin(ServerPlayer.class)
public class TaiyuanDeathGuardMixin {

    @Inject(method = "die", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$guardTaiyuanDeath(DamageSource source, CallbackInfo ci) {
        ServerPlayer self = (ServerPlayer) (Object) this;
        if (self == null || self.level() == null) {
            return;
        }
        // 真死亡流程放行
        if (TaiyuanMechanics.isReallyDying(self)) {
            return;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(self.level());
        if (!TaiyuanRoles.isTaiyuan(game, self)) {
            return;
        }
        TaiyuanRoleData data = TaiyuanRoles.data(self);
        if (data == null) {
            return;
        }
        TaiyuanRoleData.State state = data.getState();
        // 里世界：本来就无敌
        if (state == TaiyuanRoleData.State.REALM) {
            ci.cancel();
            self.setHealth(self.getMaxHealth());
            return;
        }
        // 有护盾：先扣盾，人不死（对应"第一下打护盾"）
        if (TaiyuanMechanics.hasActiveShield(self)) {
            consumeOneShield(self);
            ci.cancel();
            self.setHealth(self.getMaxHealth());
            XiaoyuAddon.LOGGER.info("[太渊上卿] 外部阵亡被护盾挡下: {}", self.getName().getString());
            return;
        }
        // 无护盾：转游魂（对应"第二下才变游魂"）
        XiaoyuAddon.LOGGER.info("[太渊上卿] 外部阵亡 → 转游魂: {} (state={})",
                self.getName().getString(), state);
        ci.cancel();
        self.setHealth(self.getMaxHealth());
        TaiyuanMechanics.enterGhost(self, data, null);
    }

    /** 扣掉一层护盾（两种护甲都试一次）。 */
    private static void consumeOneShield(ServerPlayer player) {
        try {
            SREArmorPlayerComponent armor = SREArmorPlayerComponent.KEY.get(player);
            if (armor != null && armor.getArmor() > 0) {
                armor.removeArmor();
                return;
            }
        } catch (Throwable ignored) {
            // 组件不可用
        }
        try {
            SREPlayerPsychoComponent psycho = SREPlayerPsychoComponent.KEY.get(player);
            if (psycho != null && psycho.getArmour() > 0) {
                psycho.setArmour(psycho.getArmour() - 1);
                return;
            }
        } catch (Throwable ignored) {
            // 组件不可用
        }
    }
}
