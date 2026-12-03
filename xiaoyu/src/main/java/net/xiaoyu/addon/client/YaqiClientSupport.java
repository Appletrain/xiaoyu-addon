package net.xiaoyu.addon.client;

import io.wifi.starrailexpress.client.SREClient;
import net.xiaoyu.addon.role.catalog.YaqiRoles;

/**
 * 妖姬的客户端辅助查询。
 *
 * <p>为什么单独一个类、不放进 {@code YaqiRoles}：{@code YaqiRoles} 是 **common** 类
 * （由 habitrain 的 common provider 回调使用），按接入规范它**不能引用任何客户端类型**
 * （{@code SREClient} 是客户端类）。所以客户端专属的判断放这里。
 */
public final class YaqiClientSupport {

    private YaqiClientSupport() {
    }

    /**
     * 本地玩家是不是妖姬。
     *
     * <p>用源 Mod 客户端自己的 {@code SREClient.isRole(SRERole)} —— 它读的是
     * 客户端镜像的 {@code SREClient.gameComponent}，与 HUD / 皮肤等其它客户端逻辑同源，
     * 不要去 {@code SREGameWorldComponent.KEY.get(level)} 自己查（那是服务端路径）。
     */
    public static boolean isLocalPlayerYaqi() {
        if (YaqiRoles.YAQI == null) {
            return false;   // 角色还没注册（理论上不会发生）
        }
        return SREClient.isRole(YaqiRoles.YAQI);
    }
}
