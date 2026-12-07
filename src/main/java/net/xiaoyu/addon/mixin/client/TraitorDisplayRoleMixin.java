package net.xiaoyu.addon.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.xiaoyu.addon.client.TraitorDisplayRole;
import net.xiaoyu.addon.role.behavior.Traitors;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.UUID;

@Mixin(SREGameWorldComponent.class)
public abstract class TraitorDisplayRoleMixin {

    @Shadow
    @Final
    private Level world;

    @ModifyReturnValue(method = "getRole(Lnet/minecraft/world/entity/player/Player;)Lio/wifi/starrailexpress/api/SRERole;",
            at = @At("RETURN"))
    private SRERole xiaoyu$displayRole(SRERole original, Player player) {
        if (original == null || player == null || !world.isClientSide() || !Traitors.isTraitor(player.getUUID())) {
            return original;
        }
        SRERole replaced = TraitorDisplayRole.copyOf(original);
        return replaced != null ? replaced : original;
    }

    @ModifyReturnValue(method = "getRole(Ljava/util/UUID;)Lio/wifi/starrailexpress/api/SRERole;",
            at = @At("RETURN"))
    private SRERole xiaoyu$displayRoleById(SRERole original, UUID id) {
        if (original == null || id == null || !world.isClientSide() || !Traitors.isTraitor(id)) {
            return original;
        }
        SRERole replaced = TraitorDisplayRole.copyOf(original);
        return replaced != null ? replaced : original;
    }
}
