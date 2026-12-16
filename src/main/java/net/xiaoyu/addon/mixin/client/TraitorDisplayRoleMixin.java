package net.xiaoyu.addon.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.client.SREClient;
import io.wifi.starrailexpress.client.gui.HudMoodRenderer;
import io.wifi.starrailexpress.client.gui.NocturnalBlackoutLighting;
import io.wifi.starrailexpress.client.gui.TimeRenderer;
import io.wifi.starrailexpress.client.gui.TrainHudChrome;
import net.minecraft.client.Minecraft;
import net.xiaoyu.addon.client.TraitorDisplayRole;
import net.xiaoyu.addon.role.behavior.Traitors;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 只在本地玩家的显示入口使用副本，不能全局替换职业查询，否则原职业技能会丢失。 */
@Mixin({SREClient.class, HudMoodRenderer.class, TimeRenderer.class,
        TrainHudChrome.class, NocturnalBlackoutLighting.class})
public abstract class TraitorDisplayRoleMixin {
    @ModifyExpressionValue(method = {"resolveCanUseInstinct", "hasInstinctNightVision", "renderHud",
            "resolveStatusBarStartY", "detectLocalHunterNightVision"}, at = @At(value = "INVOKE",
            target = "Lio/wifi/starrailexpress/cca/SREGameWorldComponent;getRole(Lnet/minecraft/world/entity/player/Player;)Lio/wifi/starrailexpress/api/SRERole;"))
    private static SRERole xiaoyu$localDisplay(SRERole original) {
        return Traitors.isTraitor(Minecraft.getInstance().player) ? TraitorDisplayRole.copyOf(original) : original;
    }
}
