package net.xiaoyu.addon.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.client.gui.TrainHudChrome;
import net.minecraft.client.Minecraft;
import net.xiaoyu.addon.client.TraitorDisplayRole;
import net.xiaoyu.addon.role.behavior.Traitors;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(TrainHudChrome.class)
public abstract class TraitorTrainHudMixin {
    @ModifyExpressionValue(method = "resolveStatusBarStartY", at = @At(value = "INVOKE",
            target = "Lio/wifi/starrailexpress/cca/SREGameWorldComponent;getRole(Lnet/minecraft/world/entity/player/Player;)Lio/wifi/starrailexpress/api/SRERole;"))
    private static SRERole xiaoyu$statusRole(SRERole original) {
        return Traitors.isTraitor(Minecraft.getInstance().player)
                ? TraitorDisplayRole.copyOf(original) : original;
    }
}
