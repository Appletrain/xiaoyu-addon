package net.xiaoyu.addon.role.catalog;

import com.habitrain.core.api.role.v2.RoleExtensionRegistrar;
import com.habitrain.core.api.role.v2.RoleKey;
import com.habitrain.core.api.role.v2.definition.RoleCompatibilityProfile;
import com.habitrain.core.api.role.v2.definition.RoleDefinition;
import com.habitrain.core.api.role.v2.definition.RoleFactionProfile;
import com.habitrain.core.api.role.v2.definition.RolePresentation;
import com.habitrain.core.api.role.v2.definition.RoleSpawnProfile;
import io.wifi.starrailexpress.api.EggRole;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.api.TMMRoles;
import io.wifi.starrailexpress.util.ShopEntry;
import net.minecraft.world.item.ItemStack;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.item.AddonItems;
import net.xiaoyu.addon.item.WanfaTalismanItem;

import java.util.ArrayList;
import java.util.List;

import net.xiaoyu.addon.role.behavior.FalseRealmManager;
import net.xiaoyu.addon.role.state.GaoxiaodiRoleData;
/**
 * 高小弟 —— 警长阵营 / **荒的绑定同伴**（2026-10-31 用户定案）。
 *
 * <h2>生成</h2>
 * 不单独刷新（{@link #SPAWN_CHANCE_PER_TEN_THOUSAND} = 0），只由荒的
 * {@code occupationRole} 绑定带出：荒刷出时 {@code expandWithCompanionRoles}
 * 会忽略同伴自身概率，直接注入一个高小弟（官方医生→毒师同款）。
 * 出现概率跟随荒（≈ 彩蛋门 15% × 阿蒙同款 25%）。
 *
 * <h2>玩法</h2>
 * <ul>
 * <li><b>假世真界</b>：30 秒窗口内有人阵亡就全体回溯；CD 60s / 触发后 450s；无特效。</li>
 * <li><b>三真剑</b>：开局自带，机制同绯想之剑（{@link AddonItems#SANZHEN_SWORD}）。</li>
 * <li><b>万法符</b>：商店 150 金币，最多 3 张，右键复制好人技能（60% 成功，30s 复制 CD，90s 使用 CD）。</li>
 * </ul>
 *
 * <p>详细设计见 {@code docs/gao-xiaodi-huang-design.md}。
 */
public final class GaoxiaodiRoles {

    /** 角色 id：xiaoyu:gao_xiaodi */
    public static final net.minecraft.resources.ResourceLocation GAOXIAODI_ID =
            XiaoyuAddon.id("gao_xiaodi");

    /** 公告颜色：暗金（与荒的殷红区分）。 */
    private static final int ROLE_COLOR = 0xD9A441;

    /**
     * 刷新概率（万分比）= **0**：永不单独刷新。
     *
     * <p>为什么是 0 而不是 -1：-1 表示「不设概率门、正常被随机抽到」，那样高小弟会自己刷出来；
     * 用户要求「两个一起生成、荒为主」，所以这里必须是 0，只靠绑定注入。
     */
    public static final int SPAWN_CHANCE_PER_TEN_THOUSAND = 0;

    /** 人数门槛：与阿蒙一致（10）。 */
    /** 万法符售价（用户定案 150 金币）。 */
    public static final int PRICE_TALISMAN = 150;

    public static final int NEED_PLAYER_COUNT = 10;

    /** 角色实例。 */
    public static SRERole GAOXIAODI;

    /** 技能 id：xiaoyu:false_realm（假世真界） */
    public static final net.minecraft.resources.ResourceLocation FALSE_REALM_ID =
            XiaoyuAddon.id("false_realm");

    /** 未触发时的技能冷却（秒） */
    public static final int FALSE_REALM_COOLDOWN_SECONDS = 60;

    private static io.wifi.starrailexpress.api.RoleSkill.Definition falseRealmDefinition;

    private GaoxiaodiRoles() {
    }

    /**
     * 技能声明（假世真界）。
     *
     * <p>⚠️ 冷却分两段：这里的 {@code cooldownSeconds(60)} 只管「没触发」的情况；
     * 触发回溯后的 450 秒存在 {@link GaoxiaodiRoleData#getCooldownUntil()} 里，
     * 由技能入口自己拦（Core 的冷却表没有运行时改写的入口）。
     */
    public static java.util.List<com.habitrain.core.api.role.v2.skill.RoleSkillSpec> skillSpecs() {
        if (falseRealmDefinition == null) {
            falseRealmDefinition = io.wifi.starrailexpress.api.RoleSkill
                    .skill(FALSE_REALM_ID, "skill.xiaoyu.gao_xiaodi.false_realm", ctx -> {
                        net.minecraft.server.level.ServerPlayer player = ctx.player();
                        if (player == null || player.isSpectator()) {
                            return false;
                        }
                        return FalseRealmManager.start(player);
                    })
                    .cooldownSeconds(FALSE_REALM_COOLDOWN_SECONDS)
                    .showOnHud(true)
                    .announceToSelf(true)
                    .build();
        }
        return java.util.List.of(com.habitrain.core.api.role.v2.skill.RoleSkillSpec.of(falseRealmDefinition));
    }

    public static RoleKey key() {
        return RoleKey.of(GAOXIAODI_ID);
    }

    /** 由 {@link AddonRoles#registerViaHabitrain} 调用（仅声明，不提前写入静态引用）。 */
    public static SRERole register(RoleExtensionRegistrar registrar) {
        SRERole staged = registrar.add(definition());
        XiaoyuAddon.LOGGER.info("[xiaoyu] 高小弟声明已提交（待 Core 事务提交）: {}",
                staged == null ? GAOXIAODI_ID : staged.identifier());
        return staged;
    }

    public static RoleDefinition definition() {
        return RoleDefinition.builder(GAOXIAODI_ID)
                .presentation(RolePresentation.builder()
                        .color(ROLE_COLOR)
                        .moodType(SRERole.MoodType.REAL)
                        .nameKey("announcement.star.role.gao_xiaodi")
                        .descriptionKey("info.screen.roleid.gao_xiaodi")
                        .simpleDescriptionKey("info.screen.roleid.gao_xiaodi.simple")
                        .objectivesKey("announcement.star.goals.gao_xiaodi")
                        .build())
                // 阵营：乘客（好人）+ 警长阵营
                .faction(RoleFactionProfile.builder()
                        .innocent()
                        .notNeutral()
                        .vigilanteTeam()
                        .build())
                .spawn(RoleSpawnProfile.builder()
                        .defaultMax(1)
                        .enableChance(SPAWN_CHANCE_PER_TEN_THOUSAND)
                        .needPlayerCount(NEED_PLAYER_COUNT)
                        .maxPlayerCount(-1)
                        .build())
                .compatibility(RoleCompatibilityProfile.builder()
                        .canSeeCoin()
                        .canBeRandomed(false)
                        .canBeSelfSelected(false)
                        .build())
                // 2026-11-09：不移交本能能力。警长阵营本身没有透视（SRERole 默认 canUseInstinct = canUseKiller），
                // 之前这里开过 canUseInstinct，等于白送他一套杀手直觉，按用户要求去掉。
                .maxSprintTime(TMMRoles.CIVILIAN_MAX_SPRINT_TICKS)
                .canSeeTime(false)
                // 技能一次全量传入（整体替换语义：分两次注册会丢前一次）
                .skills(skillSpecs().toArray(new com.habitrain.core.api.role.v2.skill.RoleSkillSpec[0]))
                .roleFactory(GaoxiaodiRoles::buildRole)
                .build();
    }

    private static SRERole buildRole(RoleDefinition definition) {
        if (GAOXIAODI != null) {
            return GAOXIAODI;
        }
        // 与荒同为彩蛋角色（EggRole）：这样彩蛋门对两者生效一致，且未开彩蛋局时
        // EggRole#canBeRandomed 返回 false，任何随机管线都拿不到它（只能靠绑定注入）。
        return new EggRole(
                GAOXIAODI_ID,
                ROLE_COLOR,
                true,                              // isInnocent —— 好人阵营
                false,                             // canUseKiller
                SRERole.MoodType.REAL,
                TMMRoles.CIVILIAN_MAX_SPRINT_TICKS,
                false                              // canSeeTime
        ) {
            /** 开局自带三真剑（用户 2026-10-31）。 */
            @Override
            public List<ItemStack> getDefaultItems() {
                return List.of(new ItemStack(AddonItems.SANZHEN_SWORD));
            }

            /**
             * 高小弟的商店：只有万法符（用户定案 150 金币/张）。
             *
             * <p>⚠️ 不能用 {@code ShopContent.customEntries}（源 Mod 在 SERVER_STARTED 会清空），
             * 必须重写这个 getter —— 和太渊商店同一个理由。
             */
            @Override
            public ArrayList<ShopEntry> getShopEntries() {
                ArrayList<ShopEntry> entries = new ArrayList<>();
                entries.add(new ShopEntry(new ItemStack(AddonItems.WANFA_TALISMAN), PRICE_TALISMAN,
                        ShopEntry.Type.TOOL) {
                    /**
                     * 背包上限 3 张（用户定案 2026-11-01）。
                     *
                     * <p>为什么写在 {@code canBuy} 而不是 {@code onBuy}：官方购买链路是
                     * {@code ... && entry.canBuy(player) && ... && entry.onBuy(player)}，
                     * 两者都在扣款之前；但只有 {@code canBuy} 失败时才会把
                     * {@code getFailedMessage()} 显示成「购买失败：<原因>」。
                     *
                     * <p>为什么不能只靠 {@code stacksTo(3)}：那是**单格**上限，
                     * 买第二次就开第二格，背包里能有 6 张。
                     */
                    @Override
                    public boolean canBuy(net.minecraft.world.entity.player.Player player) {
                        int totalTalismans = player.getInventory().countItem(AddonItems.WANFA_TALISMAN)
                                + player.getInventory().countItem(AddonItems.WANFA_TALISMAN_COPIED);
                        if (totalTalismans >= WanfaTalismanItem.MAX_INVENTORY) {
                            setFailedMessage(net.minecraft.network.chat.Component
                                    .translatable("message.xiaoyu.gao_xiaodi.talisman_full")
                                    .withStyle(net.minecraft.ChatFormatting.RED));
                            return false;
                        }
                        return super.canBuy(player);
                    }
                });
                return entries;
            }
        }
                .setVigilanteTeam(true)
                .setCanPickUpRevolver(false)           // 不能捡枪
                .setCanSeeCoin(true)
                .setCanBeRandomedByOtherRoles(false)
                // 2026-11-09：不再 setCanUseInstinct(true)（那是杀手直觉，警长不该有）。
                .setRoleData(GaoxiaodiRoleData::new)   // 假世真界的窗口倒计时 / 触发后冷却
                .setDefaultEnableChance(SPAWN_CHANCE_PER_TEN_THOUSAND)
                .setDefaultEnableNeededPlayerCount(NEED_PLAYER_COUNT)
                .setDefaultMax(1);
    }
}
