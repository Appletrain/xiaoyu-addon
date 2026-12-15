package net.xiaoyu.addon.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import io.wifi.starrailexpress.api.RoleVisibilityService;
import io.wifi.starrailexpress.api.SRERole;
import net.minecraft.server.level.ServerPlayer;
import net.xiaoyu.addon.role.behavior.Traitors;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Map;
import java.util.UUID;

/**
 * 倒戈保留原职业，官方快照直接查询共享职业对象，无法从阵营事件得知玩家已倒戈。
 * 只补充三个按玩家判断的结果，访问级别、隐藏、伪装和查验优先级仍由官方快照处理。
 */
@Mixin(RoleVisibilityService.class)
public abstract class RoleVisibilityTraitorMixin {
    @ModifyExpressionValue(method = "snapshot", at = @At(value = "INVOKE",
            target = "Lio/wifi/starrailexpress/api/SRERole;isKillerTeam()Z"))
    private boolean xiaoyu$includeTraitorViewer(boolean original, @Local(argsOnly = true) ServerPlayer viewer) {
        return original || Traitors.isTraitor(viewer);
    }

    @ModifyExpressionValue(method = "snapshot", at = @At(value = "INVOKE",
            target = "Lio/wifi/starrailexpress/api/SRERole;isVisibleKillerTeammate()Z"))
    private boolean xiaoyu$includeTraitorTarget(boolean original, @Local Map.Entry<UUID, SRERole> entry) {
        // 快照已解析伪装，后续写入的仍是官方选择的显示职业，不能回填真实职业。
        return original || Traitors.isTraitor(entry.getKey());
    }

    @ModifyExpressionValue(method = "snapshot", at = @At(value = "INVOKE",
            target = "Lio/wifi/starrailexpress/api/SRERole;canSeeTeammateKillerRole()Z"))
    private boolean xiaoyu$showTeammateRole(boolean original, @Local(argsOnly = true) ServerPlayer viewer) {
        return original || Traitors.isTraitor(viewer);
    }
}
