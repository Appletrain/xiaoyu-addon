package net.xiaoyu.addon.client;

import io.wifi.starrailexpress.api.role.RoleClient;
import io.wifi.starrailexpress.api.data.RoleData;
import net.minecraft.client.Minecraft;
import net.xiaoyu.addon.role.state.TaiyuanRoleData;
import net.xiaoyu.addon.role.catalog.TaiyuanRoles;

/**
 * 太渊上卿的客户端辅助查询。
 *
 * <p>与 {@link YaqiClientSupport} 同理：{@code TaiyuanRoles} 是 **common** 类，
 * 不能引用客户端类型（{@code SREClient}），所以客户端判断放这里。
 */
public final class TaiyuanClientSupport {

    private TaiyuanClientSupport() {
    }

    /** 本地玩家是不是太渊上卿。 */
    public static boolean isLocalPlayerTaiyuan() {
        if (TaiyuanRoles.TAIYUAN == null) {
            return false;
        }
        return RoleClient.isRole(TaiyuanRoles.TAIYUAN);
    }

    /** 本地玩家的太渊数据（已同步到客户端），拿不到返回 null。 */
    public static TaiyuanRoleData localData() {
        var self = Minecraft.getInstance().player;
        if (self == null) {
            return null;
        }
        try {
            return RoleData.getNullable(TaiyuanRoleData.class, self);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 本地玩家是否正在附身（客户端同步状态）。 */
    public static boolean isPossessingLocal() {
        TaiyuanRoleData data = localData();
        return data != null && data.getState() == TaiyuanRoleData.State.POSSESSING;
    }
}
