package net.xiaoyu.addon.client;

import com.habitrain.core.api.role.v2.client.RoleInventoryPanelSpec.AvatarBadgeRenderer;
import com.habitrain.core.api.role.v2.client.RoleInventoryPanelSpec.PlayerAvatarGridSpec;
import com.habitrain.core.api.role.v2.client.RoleInventoryPanelSpec.Registry;
import io.wifi.starrailexpress.api.TargetSelectionFilter;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.role.state.TaiyuanRoleData;
import java.util.UUID;

/** Preserve the three role-specific click packets and cooldowns in their native widgets. */
final class RoleInventoryPanels {
    private RoleInventoryPanels() {}

    private static boolean listed(LocalPlayer self, UUID id) {
        var info = self.connection.getPlayerInfo(id);
        return info != null && self.connection.getListedOnlinePlayers().contains(info);
    }

    static void register() {
        Registry.register(new PlayerAvatarGridSpec(XiaoyuAddon.id("yaoji"), 100,
                Component.translatable("hud.xiaoyu.yaoji.pick_target"),
                self -> !YaqiClientSupport.isLocalPlayerResting() && YaqiClientSupport.canUseYaqiInventoryGrid(self),
                (self, id, alive) -> listed(self, id) && !self.getUUID().equals(id)
                        && !TargetSelectionFilter.isClientUuidBlocked(id) && !YaqiClientSupport.isPlayerResting(id),
                AvatarBadgeRenderer.NONE, (self, id) -> {}),
                (screen, x, y, info) -> new YaqiPlayerHeadWidget(x, y, info));
        Registry.register(new PlayerAvatarGridSpec(XiaoyuAddon.id("taiyuan"), 101,
                Component.translatable("hud.xiaoyu.taiyuan.pick_host"),
                self -> !YaqiClientSupport.isLocalPlayerResting() && TaiyuanClientSupport.isLocalPlayerTaiyuan(),
                (self, id, alive) -> {
                    var data = TaiyuanClientSupport.localData();
                    return data != null && listed(self, id) && data.isMarked(id)
                            && (data.getState() == TaiyuanRoleData.State.NORMAL
                            || data.getState() == TaiyuanRoleData.State.POSSESSING);
                }, AvatarBadgeRenderer.NONE, (self, id) -> {}),
                (screen, x, y, info) -> new TaiyuanHeadWidget(x, y, info));
        for (boolean bound : new boolean[]{false, true}) {
            Registry.register(new PlayerAvatarGridSpec(XiaoyuAddon.id(bound ? "jiuhu_master" : "jiuhu_feed"), 102,
                    Component.translatable(bound ? "hud.xiaoyu.jiuhu.master_bound" : "hud.xiaoyu.jiuhu.pick_master"),
                    self -> {
                        if (YaqiClientSupport.isLocalPlayerResting() || !JiuhuClientSupport.isLocalPlayerJiuhu()) return false;
                        var data = JiuhuClientSupport.localData();
                        return data != null && data.hasMaster() == bound;
                    }, (self, id, alive) -> {
                        var data = JiuhuClientSupport.localData();
                        return data != null && listed(self, id)
                                && (data.hasMaster() ? id.equals(data.getMaster()) : data.isFedBy(id));
                    }, AvatarBadgeRenderer.NONE, (self, id) -> {}),
                    (screen, x, y, info) -> new JiuhuHeadWidget(x, y, info));
        }
    }
}
