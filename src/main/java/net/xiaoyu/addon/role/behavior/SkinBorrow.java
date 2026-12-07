package net.xiaoyu.addon.role.behavior;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.xiaoyu.addon.XiaoyuAddon;
import pro.fazeclan.river.stupid_express.modifier.split_personality.cca.SkinSplitPersonalityComponent;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 「借皮肤」——夺舍后让**所有人**都看到宿主的皮肤，并在对局结束后**必定复原**。
 *
 * <h2>为什么不能只调用 {@code sync()}</h2>
 * 源 Mod 的 {@link SkinSplitPersonalityComponent} 由客户端渲染器
 * （{@code MorphlingRendererMixin#getTextureLocation}）直接读取。
 * 但 {@code ComponentKey.sync(provider)} 只保证"该同步的人收到"，
 * 在**中途换皮**（我们是夺舍瞬间才设）时，其它玩家往往已经在追踪你了，
 * 于是只有**自己**能看到新皮肤 —— 这就是用户 2026-10-22 反馈的
 * 「皮肤只有自己能看到」。
 *
 * <p>修法：用 {@code syncWith(收件人, provider)} **逐个玩家**推送，
 * 保证当时在线的每个人都收到一次。
 *
 * <h2>为什么还要自己复原</h2>
 * 源 Mod 在 {@code resetPlayer} 里有清皮肤（{@code PlayerResetMixin:113-114}），
 * 但实测对局结束后**自己**仍看到别人的皮肤。所以这里额外记下"我们改过谁"，
 * 对局一结束就主动 {@code clear() + 广播}，不依赖源 Mod 的时机。
 */
public final class SkinBorrow {

    /** 被我们改过皮肤（且尚未复原）的玩家。 */
    private static final Set<UUID> BORROWED = ConcurrentHashMap.newKeySet();

    private SkinBorrow() {
    }

    /** 把 {@code skinUuid} 的皮肤套到 {@code target} 身上，并推给**所有在线玩家**。 */
    public static void apply(ServerPlayer target, UUID skinUuid) {
        if (target == null || skinUuid == null) {
            return;
        }
        try {
            SkinSplitPersonalityComponent skin = SkinSplitPersonalityComponent.KEY.get(target);
            skin.setSkinToAppearAs(skinUuid);
            BORROWED.add(target.getUUID());
            broadcast(target);
            XiaoyuAddon.LOGGER.info("[太渊上卿] 借皮肤: {} 使用 {} 的皮肤（已推送给全体玩家）",
                    target.getName().getString(), skinUuid);
        } catch (Throwable t) {
            XiaoyuAddon.LOGGER.warn("[太渊上卿] 设置皮肤失败: {}", t.toString());
        }
    }

    /** 清掉皮肤并推给所有在线玩家。 */
    public static void restore(ServerPlayer target) {
        if (target == null) {
            return;
        }
        try {
            SkinSplitPersonalityComponent skin = SkinSplitPersonalityComponent.KEY.get(target);
            skin.clear();
            BORROWED.remove(target.getUUID());
            // ⚠️ 这里**不能**只靠 syncWith：官方 writeToSyncNbt 在值为 null 时什么都不写，
            //    「清空」同步过去是空 tag，客户端 readFromSyncNbt 不会覆盖旧值 ——
            //    本地玩家会一直看到借来的皮肤（别人因为实体重建所以看着正常）。
            //    所以清空走我们自己的显式包，客户端直接改本地副本。
            sendClear(target);
            XiaoyuAddon.LOGGER.info("[太渊上卿] 皮肤复原: {}", target.getName().getString());
        } catch (Throwable t) {
            XiaoyuAddon.LOGGER.warn("[太渊上卿] 复原皮肤失败: {}", t.toString());
        }
    }

    /** 广播「清除某玩家的借皮」给所有人（含本人）。 */
    private static void sendClear(ServerPlayer target) {
        MinecraftServer server = target.getServer();
        if (server == null) {
            return;
        }
        for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
            try {
                net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(viewer,
                        new net.xiaoyu.addon.network.SkinClearS2C(target.getUUID()));
            } catch (Throwable t) {
                XiaoyuAddon.LOGGER.warn("[太渊上卿] 清除皮肤包发送失败: {}", t.toString());
            }
        }
    }

    /**
     * 对局结束后的兜底复原（每 tick 调一次，只在"己方改过皮肤 + 对局未运行"时动手）。
     */
    public static void restoreIfRoundOver(MinecraftServer server, boolean gameRunning) {
        if (server == null || gameRunning || BORROWED.isEmpty()) {
            return;
        }
        for (UUID id : Set.copyOf(BORROWED)) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null) {
                BORROWED.remove(id);   // 已经离线，无需处理
                continue;
            }
            restore(p);
        }
    }

    /** 把 {@code target} 的皮肤组件逐个推给所有在线玩家（含自己）。 */
    private static void broadcast(ServerPlayer target) {
        MinecraftServer server = target.getServer();
        if (server == null) {
            return;
        }
        // CCA 的 ComponentProvider 是混入到 Entity 上的接口（编译期不可见），运行时强转即可
        org.ladysnake.cca.api.v3.component.ComponentProvider provider =
                (org.ladysnake.cca.api.v3.component.ComponentProvider) (Object) target;
        for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
            try {
                SkinSplitPersonalityComponent.KEY.syncWith(viewer, provider);
            } catch (Throwable t) {
                XiaoyuAddon.LOGGER.warn("[太渊上卿] 同步皮肤给 {} 失败: {}",
                        viewer.getName().getString(), t.toString());
            }
        }
    }
}
