package net.xiaoyu.addon.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import net.xiaoyu.addon.role.behavior.Traitors;
import org.agmas.noellesroles.game.roles.innocence.ghost.GhostPlayerComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.UUID;

/**
 * 芙兰「背水一战」与幽魂「最后读秒」的存活统计只认职业卡、不认玩家阵营。
 *
 * <p>倒戈者被转换后角色对象仍是原平民卡（设计如此：保留技能/商店/皮肤），于是这两个方法的循环
 * 会把他当成平民计数：真平民死光时 {@code aliveCivilianCount} 仍大于 0，背水一战不触发；
 * 幽魂的「只剩 1 名平民」同理被撑大。</p>
 *
 * <p>官方这两个方法读的是职业对象上的 {@code role.isInnocent()}，对象是全服共享的单例，
 * 没法区分「同一张卡、不同阵营」的玩家，所以只能在方法内部按玩家跳过：让 {@code getRole}
 * 对倒戈者返回 null，循环里的 {@code if (role == null) continue} 自然把他两边都不算。
 * 这正是我们定的口径（中立偏杀手，两边都不占名额），也不碰胜负判定和其他角色。</p>
 *
 * <p>上游若把统计改成按玩家（见 README §11.23 的上游建议），本 Mixin 可整段删除，结果一致。
 * {@code require = 0}：上游重命名/移动了这两个方法时静默失效，不让客户端启动崩溃。</p>
 */
@Mixin(GhostPlayerComponent.class)
public abstract class TraitorLastStandCountMixin {

    @WrapOperation(
            method = {"checkLastStand", "checkFuranLastStand"},
            at = @At(value = "INVOKE",
                    target = "Lio/wifi/starrailexpress/cca/SREGameWorldComponent;getRole(Ljava/util/UUID;)Lio/wifi/starrailexpress/api/SRERole;"),
            require = 0)
    private SRERole xiaoyu$skipTraitorInLastStandCount(SREGameWorldComponent world, UUID id, Operation<SRERole> original) {
        return Traitors.isTraitor(id) ? null : original.call(world, id);
    }
}
