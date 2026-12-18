package net.xiaoyu.addon.role.catalog;

import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import com.habitrain.core.api.role.v2.RoleExtensionRegistrar;
import com.habitrain.core.api.role.v2.RoleKey;
import com.habitrain.core.api.role.v2.definition.RoleCompatibilityProfile;
import com.habitrain.core.api.role.v2.definition.RoleDefinition;
import com.habitrain.core.api.role.v2.definition.RoleEconomyProfile;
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

import net.xiaoyu.addon.role.action.TaiyuanShop;
import net.xiaoyu.addon.role.action.TaiyuanSkills;
import net.xiaoyu.addon.role.behavior.TaiyuanMechanics;
import net.xiaoyu.addon.role.state.TaiyuanRoleData;
/**
 * 太渊上卿 —— 杀手阵营 / 附身·夺舍型角色（2026-10-20 用户定案）。
 *
 * <h2>玩法总览</h2>
 * <ul>
 * <li><b>标记</b>：G 标记身前 2 格内的玩家，最多 <b>3</b> 个；被杀才移除。
 * 被标记者在杀手 instinct 里由**绿变紫**。</li>
 * <li><b>附身</b>：E 开背包 → 点头像远距离附身（旁观宿主视角、不能动/打、替宿主抗一次伤害）。</li>
 * <li><b>脱离 → 里世界</b>：25 秒隐身+不可被攻击+粒子拖尾；之后 25 秒禁用刀枪技能。</li>
 * <li><b>游魂</b>：死亡后 15 秒（隐身、可被击中、禁一切）；可附身活人/尸体 30 秒夺舍。</li>
 * <li><b>能量</b>：附身平民/警长每秒 +1；非附身刀杀好人/中立 +30；满 300 用 Shift+G 开疯魔。</li>
 * <li><b>商店</b>：刀 105 / 黑灯 100 / 左轮 285 / 烟雾弹 35。</li>
 * </ul>
 *
 * <p>详细设计见 {@code docs/taiyuan-shangqing-design.md}。
 * 状态机实现见 {@link TaiyuanMechanics}，数据见 {@link TaiyuanRoleData}。
 */
public final class TaiyuanRoles {

    /** 角色 id：xiaoyu:taiyuan_shangqing */
    public static final net.minecraft.resources.ResourceLocation TAIYUAN_ID =
            XiaoyuAddon.id("taiyuan_shangqing");

    /** 公告颜色：深渊紫。 */
    private static final int ROLE_COLOR = 0x4A2C6D;

    /**
     * 刷新概率（万分比）= **-1**，即"不设概率门，正常被随机抽到"。
     * 语义见 {@link YaqiRoles#SPAWN_CHANCE_PER_TEN_THOUSAND} 的注释（同一套判定）。
     */
    public static final int SPAWN_CHANCE_PER_TEN_THOUSAND = -1;

    /** 角色实例。 */
    public static SRERole TAIYUAN;

    private TaiyuanRoles() {
    }

    /** 角色 key（Core 侧身份）。 */
    public static RoleKey key() {
        return RoleKey.of(TAIYUAN_ID);
    }

    /** 由 {@link AddonRoles#registerViaHabitrain} 调用（仅声明，不提前写入静态引用）。 */
    public static SRERole register(RoleExtensionRegistrar registrar) {
        SRERole staged = registrar.add(definition());
        XiaoyuAddon.LOGGER.info("[xiaoyu] 太渊上卿声明已提交（待 Core 事务提交）: {}",
                staged == null ? TAIYUAN_ID : staged.identifier());
        return staged;
    }

    public static RoleDefinition definition() {
        return RoleDefinition.builder(TAIYUAN_ID)
                // ---------- 展示 ----------
                .presentation(RolePresentation.builder()
                        .color(ROLE_COLOR)
                        .moodType(SRERole.MoodType.FAKE)
                        .nameKey("announcement.star.role.taiyuan_shangqing")
                        .descriptionKey("info.screen.roleid.taiyuan_shangqing")
                        .simpleDescriptionKey("info.screen.roleid.taiyuan_shangqing.simple")
                        .objectivesKey("announcement.star.goals.taiyuan_shangqing")
                        .build())
                // ---------- 阵营：杀手 ----------
                .faction(RoleFactionProfile.builder()
                        .killer()
                        .notNeutral()
                        .build())
                // ---------- 刷新：不设概率门 / 每局 1 个 ----------
                .spawn(RoleSpawnProfile.builder()
                        .defaultMax(1)
                        .enableChance(SPAWN_CHANCE_PER_TEN_THOUSAND)
                        .needPlayerCount(-1)
                        .maxPlayerCount(-1)
                        .build())
                // ---------- 兼容性 ----------
                .compatibility(RoleCompatibilityProfile.builder()
                        .canSeeCoin()
                        .canBeRandomed(false)
                        .build())
                // ---------- 可见性：instinct 夜视 + 能看到杀手同伙 ----------
                .visibility(RoleVisibilityProfile.builder()
                        .canUseInstinct()
                        .instinctNightVision()
                        .canSeeTeammateKiller()
                        .build())
                // ---------- 商店 ----------
                .economy(RoleEconomyProfile.builder()
                        .entries(TaiyuanShop.sreEntries().toArray(new ShopEntry[0]))
                        .build())
                // 体力：杀手规则 —— 无体力条
                .maxSprintTime(Integer.MAX_VALUE)
                .canSeeTime(true)
                // ---------- 技能：G（标记 / 脱离 / 大招） ----------
                .skills(TaiyuanSkills.specs().toArray(
                        new com.habitrain.core.api.role.v2.skill.RoleSkillSpec[0]))
                // ---------- 工厂：完整配置的杀手 NormalRole ----------
                .roleFactory(TaiyuanRoles::buildRole)
                .build();
    }

    private static SRERole buildRole(RoleDefinition definition) {
        if (TAIYUAN != null) {
            return TAIYUAN;
        }
        NormalRole role = new NormalRole(
                TAIYUAN_ID,
                ROLE_COLOR,
                false,                            // isInnocent —— 杀手阵营
                true,                             // canUseKiller
                SRERole.MoodType.FAKE,
                Integer.MAX_VALUE,                // 无体力条
                true                              // canSeeTime
        ) {
            @Override
            public ArrayList<ShopEntry> getShopEntries() {
                return new ArrayList<>(TaiyuanShop.sreEntries());
            }
        };

        return role
                .setCanSeeCoin(true)
                .setCanSeeTime(true)
                .setCanUseInstinctAndNightVision(true)
                .setCanBeRandomedByOtherRoles(false)
                .setDefaultEnableChance(SPAWN_CHANCE_PER_TEN_THOUSAND)
                .setDefaultMax(1)
                .setRoleData(TaiyuanRoleData::new)
                .setServerGameTickEvent(TaiyuanRoles::tick);
    }

    /** 每 tick：推进状态机 + 清理已死亡目标的标记 + 检测职业被切换。 */
    private static void tick(ServerPlayer player, SREGameWorldComponent game) {
        if (player == null || game == null) {
            return;
        }
        TaiyuanRoleData data = data(player);
        if (data == null) {
            return;
        }
        // ① 职业被别的 mod 换掉（失忆/脑震荡/血仆…）→ 立刻清空并强制脱离
        if (TAIYUAN != null && !game.isRole(player, TAIYUAN)) {
            TaiyuanMechanics.onRoleLost(player, data);
            return;
        }
        // ② 被标记者死亡 → 移除标记（3/3 → 2/3）
        if (!data.getMarks().isEmpty()) {
            boolean changed = data.getMarks().removeIf(id -> {
                ServerPlayer p = TaiyuanMechanics.resolvePlayer(player.serverLevel(), id);
                return p == null || !PlayerParticipation.isActive(p);
            });
            if (changed) {
                data.sync();
            }
        }
        // ③ 状态机
        TaiyuanMechanics.tick(player, data);
    }

    /** 便捷：取太渊的角色数据。 */
    public static TaiyuanRoleData data(ServerPlayer player) {
        return io.wifi.starrailexpress.api.data.RoleData.getNullable(TaiyuanRoleData.class, player);
    }

    /** 该玩家是不是太渊上卿。 */
    public static boolean isTaiyuan(SREGameWorldComponent game, ServerPlayer player) {
        return game != null && player != null && TAIYUAN != null && game.isRole(player, TAIYUAN);
    }

    /** 全部线上玩家里的太渊（用于反查宿主被谁附身）。 */
    public static List<ServerPlayer> allTaiyuan(net.minecraft.server.MinecraftServer server) {
        List<ServerPlayer> out = new ArrayList<>();
        if (server == null) {
            return out;
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (isTaiyuan(SREGameWorldComponent.KEY.get(p.level()), p)) {
                out.add(p);
            }
        }
        return out;
    }
}
