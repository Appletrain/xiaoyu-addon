package net.xiaoyu.addon.role.catalog;

import com.habitrain.core.api.role.v2.RoleExtensionRegistrar;
import com.habitrain.core.api.role.v2.RoleKey;
import com.habitrain.core.api.role.v2.definition.RoleCompatibilityProfile;
import com.habitrain.core.api.role.v2.definition.RoleDefinition;
import com.habitrain.core.api.role.v2.definition.RoleFactionProfile;
import com.habitrain.core.api.role.v2.definition.RolePresentation;
import com.habitrain.core.api.role.v2.definition.RoleSpawnProfile;
import com.habitrain.core.api.role.v2.definition.RoleVisibilityProfile;
import io.wifi.starrailexpress.api.NormalRole;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.util.ShopEntry;
import net.minecraft.server.level.ServerPlayer;
import net.xiaoyu.addon.XiaoyuAddon;

import java.util.ArrayList;
import java.util.List;

import net.xiaoyu.addon.role.behavior.YouhunMechanics;
import net.xiaoyu.addon.role.state.YouhunRoleData;
/**
 * 游魂（{@code xiaoyu:youhun}）—— 杀手阵营的**真实角色**（2026-10-21 用户定案）。
 *
 * <h2>定位</h2>
 * 游魂不是一个独立玩法，而是**太渊上卿的中间形态**：
 * <ul>
 * <li>太渊附身的宿主被**非杀手玩家**击杀（或太渊本人受到致死伤害）时，
 *     通过 {@code game.setRoles(...)} 把太渊**切换成游魂**；</li>
 * <li>游魂 <b>15 秒</b> 内必须附身活人或尸体，否则阵亡；</li>
 * <li>附身 30 秒无人打断 → **夺舍**：变回原版杀手、得刀、金币清零、继承皮肤；</li>
 * <li>**不可随机生成**：刷新数 0、不可被随机抽到、玩家不能选。</li>
 * </ul>
 */
public final class YouhunRoles {

    /** 角色 id：xiaoyu:youhun */
    public static final net.minecraft.resources.ResourceLocation YOUHUN_ID =
            XiaoyuAddon.id("youhun");

    /** 公告颜色：幽紫（偏灰）。 */
    private static final int ROLE_COLOR = 0x2B1B3A;

    /** 角色实例。 */
    public static SRERole YOUHUN;

    private YouhunRoles() {
    }

    public static RoleKey key() {
        return RoleKey.of(YOUHUN_ID);
    }

    /** 由 {@link AddonRoles#registerViaHabitrain} 调用（仅声明，不提前写入静态引用）。 */
    public static SRERole register(RoleExtensionRegistrar registrar) {
        SRERole staged = registrar.add(definition());
        XiaoyuAddon.LOGGER.info("[xiaoyu] 游魂声明已提交（待 Core 事务提交）: {}",
                staged == null ? YOUHUN_ID : staged.identifier());
        return staged;
    }

    public static RoleDefinition definition() {
        return RoleDefinition.builder(YOUHUN_ID)
                .presentation(RolePresentation.builder()
                        .color(ROLE_COLOR)
                        .moodType(SRERole.MoodType.FAKE)
                        .nameKey("announcement.star.role.youhun")
                        .descriptionKey("info.screen.roleid.youhun")
                        .simpleDescriptionKey("info.screen.roleid.youhun.simple")
                        .objectivesKey("announcement.star.goals.youhun")
                        .build())
                // 杀手阵营（用户 2026-10-21 定案）
                .faction(RoleFactionProfile.builder()
                        .killer()
                        .notNeutral()
                        .build())
                // 刷新：**永不随机生成**（数量 0；同时工厂里禁掉 canBeRandomed）
                .spawn(RoleSpawnProfile.builder()
                        .defaultMax(0)
                        .enableChance(-1)
                        .needPlayerCount(-1)
                        .maxPlayerCount(-1)
                        .build())
                .compatibility(RoleCompatibilityProfile.builder()
                        .canSeeCoin()
                        .canBeRandomed(false)
                        .hiddenForRotation(true)
                        .canBeSelfSelected(false)
                        .build())
                .visibility(RoleVisibilityProfile.builder()
                        .canUseInstinct()
                        .instinctNightVision()
                        .canSeeTeammateKiller()
                        .build())
                // 无体力条（杀手规则）
                .maxSprintTime(Integer.MAX_VALUE)
                .canSeeTime(true)
                // 无技能：游魂只能右键附身
                .roleFactory(YouhunRoles::buildRole)
                .build();
    }

    private static SRERole buildRole(RoleDefinition definition) {
        if (YOUHUN != null) {
            return YOUHUN;
        }
        NormalRole role = new NormalRole(
                YOUHUN_ID,
                ROLE_COLOR,
                false,                            // isInnocent —— 杀手阵营
                true,                             // canUseKiller
                SRERole.MoodType.FAKE,
                Integer.MAX_VALUE,
                true
        ) {
            @Override
            public ArrayList<ShopEntry> getShopEntries() {
                return new ArrayList<>();      // 游魂没有商店
            }
        };

        return role
                .setCanSeeCoin(true)
                .setCanSeeTime(true)
                .setCanUseInstinctAndNightVision(true)
                // 官方「不可随机生成」三件套（参考源 Mod 的 Diver 等隐藏职业）：
                //   ① 不进别的职业的随机池
                //   ② 刷新数量 0
                //   ③ 不在角色轮换名单里显示（RoleRotationScreen 会读这个 flag）
                .setCanBeRandomedByOtherRoles(false)
                .setHiddenForRoleRotation(true)
                .setDefaultEnableChance(-1)
                .setDefaultMax(0)
                .setRoleData(YouhunRoleData::new)
                .setServerGameTickEvent(YouhunRoles::tick);
    }

    private static void tick(ServerPlayer player, SREGameWorldComponent game) {
        if (player == null || game == null) {
            return;
        }
        YouhunRoleData data = data(player);
        if (data == null) {
            return;
        }
        YouhunMechanics.tick(player, data);
    }

    /** 便捷：取游魂的角色数据。 */
    public static YouhunRoleData data(ServerPlayer player) {
        return io.wifi.starrailexpress.api.data.RoleData.getNullable(YouhunRoleData.class, player);
    }

    /** 该玩家是不是游魂。 */
    public static boolean isYouhun(SREGameWorldComponent game, ServerPlayer player) {
        return game != null && player != null && YOUHUN != null && game.isRole(player, YOUHUN);
    }

    /** 全部线上玩家里的游魂。 */
    public static List<ServerPlayer> all(ServerPlayer any) {
        List<ServerPlayer> out = new ArrayList<>();
        if (any == null || any.getServer() == null) {
            return out;
        }
        for (ServerPlayer p : any.getServer().getPlayerList().getPlayers()) {
            if (isYouhun(SREGameWorldComponent.KEY.get(p.level()), p)) {
                out.add(p);
            }
        }
        return out;
    }
}
