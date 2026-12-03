package net.xiaoyu.addon.client;

import io.wifi.starrailexpress.event.client.OnRenderRoleName;
import io.wifi.starrailexpress.util.TrueFalseAndCustomResult;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.network.chat.Component;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.network.DisguiseNameS2C;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 客户端：把「夺舍者」的准星名牌换成宿主的名字。
 *
 * <h2>为什么只需要改这一处</h2>
 * 官方在 {@code mixin.client.restrictions.PlayerEntityRendererMixin#tmm$disableNameTags}
 * 里把原版 {@code PlayerRenderer#renderNameTag} 整个取消了 —— 游戏里唯一显示玩家名字的地方
 * 就是 {@code RoleNameRenderer#renderHud} 的准星 HUD，而它取名字走的是
 * {@link OnRenderRoleName#RENDER_PLAYER_NAME} 事件（默认值就是
 * {@code target.getDisplayName()}）。所以在这里返回自定义文本 = 全场改名，
 * 不需要碰 {@code Entity#setCustomName}、TAB 列表和实体名。
 *
 * <p>变形者（{@code morphling}）用的是同一个事件，只是它的数据源是它自己的组件；
 * 我们的数据源是服务端推下来的 {@link DisguiseNameS2C}（原因见该包的注释）。
 *
 * <h2>为什么要在这里兜「断线清空」</h2>
 * 假名表是进程级静态表，换服务器/重进世界不清就会带到下一场对局。
 */
public final class UsurpNameClient {

    /** 玩家 UUID → 假名。 */
    private static final Map<UUID, String> NAMES = new ConcurrentHashMap<>();

    private UsurpNameClient() {
    }

    public static void register() {
        // 服务端推来的假名（空串 = 清除）
        ClientPlayNetworking.registerGlobalReceiver(DisguiseNameS2C.ID, (payload, context) ->
                context.client().execute(() -> {
                    if (payload.name().isEmpty()) {
                        NAMES.remove(payload.target());
                    } else {
                        NAMES.put(payload.target(), payload.name());
                    }
                }));

        // 准星 HUD 的名字替换：没记录到这个人才走官方默认逻辑
        OnRenderRoleName.RENDER_PLAYER_NAME.register((self, target, ctx, tickCounter, font) -> {
            String name = NAMES.get(target.getUUID());
            if (name == null) {
                return TrueFalseAndCustomResult.<Component>pass();
            }
            return TrueFalseAndCustomResult.custom(Component.literal(name));
        });

        // 退出世界：静态表归零，不能带到下一场
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> NAMES.clear());

        XiaoyuAddon.LOGGER.info("[太渊上卿] 客户端假名渲染已注册");
    }
}
