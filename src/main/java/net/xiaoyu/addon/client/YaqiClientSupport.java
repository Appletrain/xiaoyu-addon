package net.xiaoyu.addon.client;

import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.client.SREClient;
import net.minecraft.client.player.LocalPlayer;
import net.xiaoyu.addon.role.catalog.YaqiRoles;

import java.util.UUID;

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

    /** 本地玩家当前是否处于淘汰休息区（/rest）。 */
    public static boolean isLocalPlayerResting() {
        try {
            return com.habitrain.core.client.EliminatedRestPromptState.isResting();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static volatile java.lang.reflect.Method clientRestingCheck;
    private static volatile boolean clientRestingResolved;

    /** 指定 UUID 玩家当前是否处于淘汰休息区（/rest）。 */
    public static boolean isPlayerResting(UUID uuid) {
        if (uuid == null) {
            return false;
        }
        var self = net.minecraft.client.Minecraft.getInstance().player;
        if (self != null && uuid.equals(self.getUUID()) && isLocalPlayerResting()) {
            return true;
        }
        try {
            java.lang.reflect.Method method = clientRestingCheck;
            if (!clientRestingResolved) {
                clientRestingResolved = true;
                try {
                    Class<?> cls = Class.forName("com.habitrain.core.game.sre.rest.ClientRestingPlayersState");
                    method = cls.getMethod("isResting", UUID.class);
                    clientRestingCheck = method;
                } catch (Throwable ignored) {
                    method = null;
                }
            }
            return method != null && Boolean.TRUE.equals(method.invoke(null, uuid));
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * 本地玩家是否满足展示并使用妖姬背包头像网格的条件：
     * 必须处于对局运行中、本地存活非旁观、未进入淘汰休息区且角色为妖姬。
     */
    public static boolean canUseYaqiInventoryGrid(LocalPlayer player) {
        if (player == null || YaqiRoles.YAQI == null || SREClient.gameComponent == null) {
            return false;
        }
        if (!SREClient.isGameRunning()
                || SREClient.gameComponent.getGameStatus() == SREGameWorldComponent.GameStatus.INACTIVE) {
            return false;
        }
        if (player.isSpectator()
                || !SREClient.isPlayerAliveAndInSurvival()
                || isLocalPlayerResting()
                || isPlayerResting(player.getUUID())) {
            return false;
        }
        return SREClient.isRole(YaqiRoles.YAQI);
    }
}
