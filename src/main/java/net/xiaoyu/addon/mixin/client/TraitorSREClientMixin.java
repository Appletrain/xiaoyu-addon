package net.xiaoyu.addon.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.client.SREClient;
import net.minecraft.client.Minecraft;
import net.xiaoyu.addon.client.TraitorDisplayRole;
import net.xiaoyu.addon.role.behavior.Traitors;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SREClient.class)
public abstract class TraitorSREClientMixin {
    @ModifyExpressionValue(method = "resolveCanUseInstinct", at = @At(value = "INVOKE",
            target = "Lio/wifi/starrailexpress/cca/SREGameWorldComponent;getRole(Lnet/minecraft/world/entity/player/Player;)Lio/wifi/starrailexpress/api/SRERole;"))
    private static SRERole xiaoyu$instinctRole(SRERole original) {
        return localDisplay(original);
    }

    @ModifyExpressionValue(method = "hasInstinctNightVision", at = @At(value = "INVOKE",
            target = "Lio/wifi/starrailexpress/cca/SREGameWorldComponent;getRole(Lnet/minecraft/world/entity/player/Player;)Lio/wifi/starrailexpress/api/SRERole;"))
    private static SRERole xiaoyu$nightVisionRole(SRERole original) {
        return localDisplay(original);
    }

    private static SRERole localDisplay(SRERole original) {
        return Traitors.isTraitor(Minecraft.getInstance().player)
                ? TraitorDisplayRole.copyOf(original) : original;
    }
}
