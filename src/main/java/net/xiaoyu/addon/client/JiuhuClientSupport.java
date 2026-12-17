package net.xiaoyu.addon.client;

import io.wifi.starrailexpress.api.data.RoleData;
import io.wifi.starrailexpress.client.SREClient;
import net.minecraft.client.Minecraft;
import net.xiaoyu.addon.role.state.JiuhuRoleData;
import net.xiaoyu.addon.role.catalog.JiuhuRoles;

/**
 * 酒狐的客户端辅助查询（{@link JiuhuRoles} 是 common 类，不能引用客户端类型）。
 */
public final class JiuhuClientSupport {

    private JiuhuClientSupport() {
    }

    /** 任意玩家在客户端视角下是不是酒狐（按 identifier 兼容倒戈者显示副本）。 */
    public static boolean isJiuhu(net.minecraft.world.entity.player.Player player) {
        if (player == null) {
            return false;
        }
        var localPlayer = Minecraft.getInstance().player;
        if (localPlayer != null && localPlayer.getUUID().equals(player.getUUID())) {
            if (SREClient.gameComponent == null) {
                return false;
            }
            var role = SREClient.gameComponent.getRole(player);
            return role != null && JiuhuRoles.JIUHU_ID.equals(role.identifier());
        }
        return JiuhuNameVisibilityClient.isFox(player.getUUID());
    }

    /** 本地玩家是不是酒狐（按 identifier 兼容倒戈者显示副本）。 */
    public static boolean isLocalPlayerJiuhu() {
        return isJiuhu(Minecraft.getInstance().player);
    }

    /** 本地玩家的酒狐数据（已同步到客户端），拿不到返回 null。 */
    public static JiuhuRoleData localData() {
        var self = Minecraft.getInstance().player;
        if (self == null) {
            return null;
        }
        try {
            return RoleData.getNullable(JiuhuRoleData.class, self);
        } catch (Throwable t) {
            return null;
        }
    }
}
