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
import com.habitrain.core.api.role.v2.skill.RoleSkillSpec;
import io.wifi.starrailexpress.api.NormalRole;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.util.ShopEntry;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.xiaoyu.addon.XiaoyuAddon;

import java.util.ArrayList;
import java.util.List;

import net.xiaoyu.addon.role.action.AddonSkills;
import net.xiaoyu.addon.role.action.YaqiClientEffects;
import net.xiaoyu.addon.role.action.YaqiShop;
import net.xiaoyu.addon.role.config.AddonSpawnInfoConfig;
import net.xiaoyu.addon.role.state.YaqiRoleData;
/**
 * 妖姬 —— 杀手阵营 / 控制型角色（2026-10-16 用户定案）。
 *
 * <h2>玩法总览</h2>
 * <ul>
 * <li><b>能力①【变形】</b>（冷却 75 秒）：打开背包点击某玩家头像 → 该玩家**随机**变成
 * 鸡/猪/猫/狗之一，持续 20 秒。期间对方：无法开麦、无法使用技能、无法使用物品栏道具，
 * 仍可被正常击杀；鸡形态获得缓降。可被其他妖姬再变
 * （重新随机物种 + 倒计时重置 20 秒）。</li>
 * <li><b>能力②【黑雾】</b>（冷却 100 秒）：变成一团黑雾并获得速度 I，持续 10 秒。
 * 期间**攻击者**位于自身 3 格内的阵亡一律免疫（**纵火、巫毒除外**）；
 * **妖姬自己仍可正常攻击**（拿刀杀人不受影响）。</li>
 * <li><b>商店</b>：与普通杀手相同，但**移除狂暴与手雷**，新增「妖姬领域」（150）。</li>
 * <li><b>妖姬领域</b>（150）：18 格内好人阵营玩家 → 缓慢 II，自身 → 速度 I，持续 20 秒。</li>
 * </ul>
 *
 * <h2>注册路径</h2>
 * 与长虹仙一致：由 {@link HabitrainRoleProvider} 在 habitrain v2 的
 * {@code register(registrar)} 回调里，通过 {@code registrar.add(RoleDefinition)} 托管注册。
 * 技能在 {@link #definition()} 里经 {@code RoleDefinition.skills(...)} **一次性全量声明**。
 *
 * <p>⚠️ 与长虹仙的关键差异：妖姬是**杀手**（{@code isInnocent=false, canUseKiller=true}），
 * 不是警长，所以 {@code isVigilanteTeam()} 为 false ⇒ {@code SRERole#isSpecialVigilante()}
 * 为 false ⇒ **不会进入 {@code applySpecialVigilanteRoles} 的第二次摇号**。
 * 因此 **{@code enableChance < 0}（-1）时概率门被整段跳过**，角色正常参与分配
 * —— 用户 2026-10-16 最终就选了这个值。不像长虹仙要平方。
 *
 * <p>⚠️ 刷新：用户定案「正常刷新概率，不做限制」⇒ 不限地图
 * （**不设** {@code specialMapRole}）、不限人数门槛。
 * 每局上限取 {@code setDefaultMax(1)}（杀手是"唯一身份"，一局一个妖姬）。
 */
public final class YaqiRoles {

    /** 妖姬角色 id：xiaoyu:yaoji */
    public static final net.minecraft.resources.ResourceLocation YAQI_ID = XiaoyuAddon.id("yaoji");

    /** 公告颜色：雾紫 */
    private static final int ROLE_COLOR = 0x6A4C93;

    /**
     * 刷新概率（万分比）= **-1**，即"不设概率门，正常被随机抽到"。
     *
     * <p>用户 2026-10-16 定案：先给 200（2%）、再改 5000（50%），最后改成 **-1**。
     *
     * <h2>-1 的准确语义（一手核对源 Mod）</h2>
     * {@code SRERole#getRoundMaxCount}（SRERole.java:1382-1388）：
     * <pre>
     * int chance = this.spawnInfo.enableChance;
     * if (chance &gt;= 0) {                       // ← chance &lt; 0 时整段跳过
     *     int nchance = random.nextInt(0, 10000);
     *     if (nchance &gt; chance) return 0;
     * }
     * </pre>
     * 所以 {@code -1} = **概率摇号这一段直接不执行**，角色照常参与本局分配，
     * 于是「正常被随机到」——不再是 50%、也不是 2%，而是不受概率门槛限制。
     *
     * <p>⚠️ 两点仍然生效（{@code -1} 只免掉概率门）：
     * <ul>
     * <li>每局上限仍是 {@code setDefaultMax(1)}（{@code spawnInfo.maxSpawn = 1}）——一局最多一个妖姬；</li>
     * <li>人数门槛 / 地图白名单（这里都没设，所以不限制）。</li>
     * </ul>
     * 实际出现频率 = 该局分到「杀手槽位」时按 {@code maxSpawn} 上限放行。
     *
     * <p>⚠️ 源 Mod 另有一处 {@code enableChance < 0} 的特殊处理
     * （{@code InitModRolesMax.java:621-627}）会把 {@code -1} 的**杀手方中立职业**
     * 强制改成 {@code 7500}。**妖姬是杀手（killer），不是中立，所以不受那条影响**，
     * {@code -1} 会原样保留。
     *
     * <p>运行时以 {@code config/starrailexpress-spawninfo.json} 的值为准（服主可改）；
     * 该条目由 {@link AddonSpawnInfoConfig#ensureEntry} 首次写入。
     */
    public static final int SPAWN_CHANCE_PER_TEN_THOUSAND = -1;

    /** 角色实例（技能注册 / 事件判定依赖它）。由 registrar.add(...) 的返回值写入。 */
    public static SRERole YAQI;

    private YaqiRoles() {
    }

    /** 角色 key（Core 侧身份）：xiaoyu:yaoji */
    public static RoleKey key() {
        return RoleKey.of(YAQI_ID);
    }

    /**
     * 由 {@link AddonRoles#registerViaHabitrain} 调用 —— 仅向事务提交角色声明，不提前写入静态引用。
     *
     * @return 事务暂存的 {@link SRERole}
     */
    public static SRERole register(RoleExtensionRegistrar registrar) {
        SRERole staged = registrar.add(definition());
        XiaoyuAddon.LOGGER.info("[xiaoyu] 妖姬声明已提交（待 Core 事务提交）: {}（商店含妖姬领域 {}）",
                staged == null ? YAQI_ID : staged.identifier(), YaqiShop.DOMAIN_PRICE);
        return staged;
    }

    /**
     * 构造妖姬的托管声明。
     *
     * <p>技能**一次全量**传入（{@code RoleSkill.register} 是整体替换语义）。
     */
    public static RoleDefinition definition() {
        List<RoleSkillSpec> skillSpecs = AddonSkills.skillSpecsForYaqi();

        return RoleDefinition.builder(YAQI_ID)
                // ---------- 展示 ----------
                .presentation(RolePresentation.builder()
                        .color(ROLE_COLOR)
                        .moodType(SRERole.MoodType.FAKE)   // 杀手用假心情（对齐源 Mod 杀手角色）
                        .nameKey("announcement.star.role.yaoji")
                        .descriptionKey("info.screen.roleid.yaoji")
                        .simpleDescriptionKey("info.screen.roleid.yaoji.simple")
                        .objectivesKey("announcement.star.goals.yaoji")
                        .build())
                // ---------- 阵营：杀手 ----------
                .faction(RoleFactionProfile.builder()
                        .killer()
                        .notNeutral()
                        .build())
                // ---------- 刷新：不设概率门(-1) / 每局 1 个 / 不限地图不限人数 ----------
                .spawn(RoleSpawnProfile.builder()
                        .defaultMax(1)
                        .enableChance(SPAWN_CHANCE_PER_TEN_THOUSAND)
                        .needPlayerCount(-1)
                        .maxPlayerCount(-1)
                        .build())
                // ---------- 兼容性：看得见金币、可被随机、不设地图限制 ----------
                .compatibility(RoleCompatibilityProfile.builder()
                        .canSeeCoin()
                        .canBeRandomed()
                        .build())
                // ---------- 可见性：instinct 管线 + 夜间视觉（对齐源 Mod 杀手的常见配置） ----------
                // ⚠️ 源 Mod 有 36 个职业用 setCanUseInstinctAndNightVision(true)，
                //    效果是「按住 instinct 键时获得夜视」（IsNightVisionMixin:79），
                //    正好覆盖「关灯 / 黑暗里看不见」这类场景。
                .visibility(RoleVisibilityProfile.builder()
                        .canUseInstinct()
                        .instinctNightVision()
                        .canSeeTeammateKiller()
                        .build())
                // ---------- 商店：默认杀手清单 − 狂暴 − 手雷 + 妖姬领域 ----------
                .economy(RoleEconomyProfile.builder()
                        .entries(YaqiShop.sreEntries().toArray(new ShopEntry[0]))
                        .build())
                // 体力：**不设体力条**（杀手规则）。Integer.MAX_VALUE = 无限冲刺 = 不画体力条，
                // 见源 Mod StaminaRenderer.java:79（只有 maxSprintTime < MAX_VALUE 才渲染）。
                .maxSprintTime(Integer.MAX_VALUE)
                // 能看见回合计时器 —— 源 Mod 的杀手（TMMRoles.KILLER 等）构造时都传 true，
                // 由 TimeRenderer / MurderTimeHud 读取（role.canSeeTime()）。
                .canSeeTime(true)
                // ---------- 技能：黑雾（变形是"开背包点头像"，不是按键技能） ----------
                .skills(skillSpecs.toArray(new RoleSkillSpec[0]))
                // ---------- 工厂：完整配置的杀手 NormalRole ----------
                .roleFactory(YaqiRoles::buildRole)
                .build();
    }

    /**
     * {@code RoleDefinition.RoleFactory}：造出完整配置的杀手 {@link NormalRole}。
     *
     * <p>Core 的两条硬校验（同长虹仙）：不得返回 {@code null}；
     * {@code role.identifier()} 必须等于 {@code definition.key().location()}。
     *
     * <p>⚠️ 与长虹仙一样，RoleDefinition 的声明字段在工厂路径下**有一部分不生效**
     * （presentation / economy / relations / book / maxSprintTime / canSeeTime
     * 只走 {@code from(def)} 构造器），所以这里必须把商店、颜色、冲刺时间都亲自设上。
     * Core 会在拿到工厂产物后**照常** applyCommonProfiles 叠加
     * faction / spawn / compatibility / visibility —— 两边值保持一致即可。
     */
    private static SRERole buildRole(RoleDefinition definition) {
        if (YAQI != null) {
            return YAQI;
        }

        NormalRole role = new NormalRole(
                YAQI_ID,
                ROLE_COLOR,
                false,                            // isInnocent    —— 杀手阵营
                true,                             // canUseKiller  —— 有杀手能力（自带刀）
                SRERole.MoodType.FAKE,
                // 体力：Integer.MAX_VALUE = 无限冲刺 = **无体力条**（杀手规则，2026-10-19 用户定案）。
                // 源 Mod StaminaRenderer.java:79 只有 maxStamina < MAX_VALUE 时才画条。
                Integer.MAX_VALUE,
                true                              // canSeeTime —— 杀手能看回合计时器（对齐 TMMRoles.KILLER）
        ) {
            /**
             * 商店 = 默认杀手清单去掉手雷与狂暴 + 妖姬领域。
             * 重写 {@code getShopEntries()}（优先级最高；源 Mod 会 clear customEntries）。
             *
             * <p>⚠️ 这里必须**显式声明** {@code ArrayList<ShopEntry>}（本文件里的
             * {@code ShopEntry} 是 Wathe 基类）：{@code List} 不变，
             * 不能把 {@code List<io.wifi...ShopEntry>} 直接当 {@code List<Wathe ShopEntry>} 返回，
             * 用 {@code new ArrayList<ShopEntry>(...)} 复制一份即可（元素类型是其子类，安全）。
             */
            @Override
            public List<ShopEntry> getShopEntries() {
                return new ArrayList<ShopEntry>(YaqiShop.sreEntries());
            }
        };

        return role
                .setCanSeeCoin(true)                       // 与杀手一致：看得见金币
                // ---- 源 Mod 杀手的「内定能力」（2026-10-20 对齐） ----
                // ① 能看回合计时器：TMMRoles.KILLER 等杀手构造时都传 canSeeTime=true。
                //    ⚠️ 必须在这里显式设置：v2 的 playerFactory 路径**不会**应用 canSeeTime。
                .setCanSeeTime(true)
                // ② instinct 夜视：按住 instinct 时获得夜视（IsNightVisionMixin:79），
                //    用来覆盖「关灯 / 黑暗里看不见」。源 Mod 有 36 个职业这么配。
                .setCanUseInstinctAndNightVision(true)
                // ③ 免疫关灯 + 免疫黑暗致死**不需要写** —— 它们是按阵营自动生效的：
                //    · SREWorldBlackoutComponent:173 只对 !canUseKiller() && !isNeutralForKiller()
                //      的玩家施加失明+黑暗；
                //    · SREGameWorldComponent:987 对 isKillerTeam() 直接跳过黑暗致死判定。
                //    妖姬 canUseKiller=true ⇒ 两条都自动满足。
                .setCanBeRandomedByOtherRoles(false)       // 唯一身份，不被别的职业连带刷出
                .setDefaultEnableChance(SPAWN_CHANCE_PER_TEN_THOUSAND)
                .setDefaultMax(1)                          // 每局最多 1 个妖姬
                .setRoleData(YaqiRoleData::new)            // 黑雾 / 两个冷却的持久化
                .setServerGameTickEvent(YaqiRoles::tickYaqi);
    }

    /**
     * 妖姬的每 tick 钩子（服务端）。
     *
     * <p>负责：
     * <ol>
     * <li>推进两个冷却与黑雾倒计时；</li>
     * <li>黑雾期间维持隐身 + 速度 I，并在结束时收尾；</li>
     * <li>阵亡 / 旁观后收尾（停黑雾、清隐身与速度）。</li>
     * </ol>
     */
    private static void tickYaqi(ServerPlayer player, SREGameWorldComponent gameWorld) {
        if (player == null) {
            return;
        }
        YaqiRoleData data = io.wifi.starrailexpress.api.data.RoleData
                .getNullable(YaqiRoleData.class, player);
        if (data == null) {
            return;
        }

        // 阵亡 / 旁观 / 淘汰休息区：收尾，且不再推进（阵亡后不该还挂着黑雾）
        if (!PlayerParticipation.isActive(player)
                || com.habitrain.core.api.MatchRestStateApi.isResting(player)) {
            if (data.isMistActive()) {
                data.clearMist();
                data.sync();
            }
            YaqiClientEffects.clearMistEffects(player);
            return;
        }

        boolean changed = data.tick();

        // 黑雾期间：续隐身 + 速度 I（只在快到期时续，避免每 tick 刷包）
        if (data.isMistActive()) {
            YaqiClientEffects.applyMistEffects(player);
        } else {
            YaqiClientEffects.clearMistEffects(player);
        }

        // 同步节奏：每 10 tick 或状态刚结束时同步一次，避免每 tick 刷包。
        // 黑雾的**冷却**不在本数据里（走技能系统，自己会同步给客户端），所以只同步这两个。
        if (changed && (data.getMistTicks() % 10 == 0
                || data.getTransformCooldownTicks() % 10 == 0)) {
            data.sync();
        }
    }

    /** 便捷：该玩家是不是妖姬。 */
    public static boolean isYaqi(SREGameWorldComponent game, ServerPlayer player) {
        return game != null && player != null && game.isRole(player, YAQI);
    }

    /** 取妖姬数据（可能为 null）。 */
    public static YaqiRoleData data(ServerPlayer player) {
        return io.wifi.starrailexpress.api.data.RoleData.getNullable(YaqiRoleData.class, player);
    }
}
