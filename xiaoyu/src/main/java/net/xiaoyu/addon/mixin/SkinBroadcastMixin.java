package net.xiaoyu.addon.mixin;

import io.wifi.starrailexpress.api.RoleComponent;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import pro.fazeclan.river.stupid_express.modifier.split_personality.cca.SkinSplitPersonalityComponent;

/**
 * 让「借皮肤」对**所有玩家**可见。
 *
 * <h2>根因</h2>
 * 源 Mod 的 {@link SkinSplitPersonalityComponent} 没有覆写
 * {@link RoleComponent#shouldSyncWith(ServerPlayer)}，于是走接口默认实现 ——
 * **只同步给本人**。这就是用户反馈"夺舍后皮肤只有自己能看到"的原因。
 *
 * <p>对比：变形者的 {@code MorphlingPlayerComponent.shouldSyncWith} 直接
 * {@code return true}，所以变形别人看得见。
 *
 * <h2>做法</h2>
 * 用 Mixin **新增一个同名方法**覆盖掉接口默认实现（目标类本身没有这个方法，
 * 所以只能"加方法"，不能 {@code @Inject}）。加上之后：
 * <ul>
 * <li>服务端 {@code sync()} / {@code syncWith(...)} 会把皮肤数据发给所有在线玩家；</li>
 * <li>客户端渲染器（{@code MorphlingRendererMixin}）就能读到别人的皮肤。</li>
 * </ul>
 */
@Mixin(SkinSplitPersonalityComponent.class)
public abstract class SkinBroadcastMixin {

    /** 覆盖 {@code RoleComponent#shouldSyncWith} 的默认实现：对所有人都同步。 */
    public boolean shouldSyncWith(ServerPlayer player) {
        return true;
    }
}
