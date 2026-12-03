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

    /** 本地玩家是不是酒狐。 */
    public static boolean isLocalPlayerJiuhu() {
        if (JiuhuRoles.JIUHU == null) {
            return false;
        }
        return SREClient.isRole(JiuhuRoles.JIUHU);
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
