package net.xiaoyu.addon.role.catalog;

import com.habitrain.core.api.EffectOwnershipApi;
import com.habitrain.core.api.role.v2.RoleExtensionRegistrar;
import com.habitrain.core.api.role.v2.RoleKey;
import com.habitrain.core.api.role.v2.definition.RoleCompatibilityProfile;
import com.habitrain.core.api.role.v2.definition.RoleDefinition;
import com.habitrain.core.api.role.v2.definition.RoleFactionProfile;
import com.habitrain.core.api.role.v2.definition.RolePresentation;
import com.habitrain.core.api.role.v2.definition.RoleSpawnProfile;
import com.habitrain.core.api.role.v2.skill.RoleSkillSpec;
import io.wifi.starrailexpress.api.EggRole;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.api.TMMRoles;
import io.wifi.starrailexpress.api.data.RoleData;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.util.SREItemUtils;
import io.wifi.starrailexpress.util.ShopEntry;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.item.AddonItems;
import net.xiaoyu.addon.sound.AddonSounds;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.xiaoyu.addon.role.action.AddonSkills;
import net.xiaoyu.addon.role.action.HuangThrallSkills;
import net.xiaoyu.addon.role.action.JiuhuSkills;
import net.xiaoyu.addon.role.action.TaiyuanSkills;
import net.xiaoyu.addon.role.behavior.AddonRoundCleanup;
import net.xiaoyu.addon.role.behavior.InheritedSkills;
import net.xiaoyu.addon.role.behavior.WanyeBloodMechanic;
import net.xiaoyu.addon.role.config.AddonSpawnInfoConfig;
import net.xiaoyu.addon.role.state.ChanghongXianRoleData;
import net.xiaoyu.addon.role.state.HuangRoleData;
/**
 * 附属模组角色（职业）注册中心。
 *
 * 长虹仙 —— 警长阵营 / **特殊警长** / **彩蛋角色**（{@link EggRole}），
 * 出现概率 = 彩蛋局 15% × 本角色 30% ≈ 4.5%（且需 12 人以上），自带商店（毒箭 75）。
 *
 * <h2>注册路径：habitrain_core 角色扩展 API v2（托管）</h2>
 * 本类**不再**直接调用 {@code TMMRoles.registerRole()}。改为由
 * {@link HabitrainRoleProvider} 实现 Fabric 入口点 {@code habitrain:role_extensions}，
 * Core 在初始化期回调它，我们通过 {@link #registerViaHabitrain(RoleExtensionRegistrar)}
 * 在**回调参数 registrar** 上声明 {@link RoleDefinition}；Core 内部完成
 * {@code TMMRoles.registerRole(...)} 与技能注册。
 *
 * <p><b>为什么用 {@code roleFactory} 而不是纯声明式字段：</b>
 * {@code RoleDefinition} 只覆盖了一部分 SRE 字段（presentation / faction / spawn /
 * compatibility / visibility / inventory / economy / relations）。长虹仙依赖的这些 SRE 设置
 * **在 v2 builder 里根本没有对应方法**：
 * {@code setCanKillWithBowAndCrossbow}、{@code setCanAutoAddMoney}、
 * {@code setSpecialVigilante}、{@code setRefreshableSpecialVigilante}、
 * {@code setServerGameTickEvent}、{@code setRoleData}、{@code setDefaultEnableChance}，
 * 以及 {@code getDefaultItems()} / {@code getShopEntries()} 两个重写。
 *
 * <p>一手核对 habitrain_core-2.0.25 字节码
 * （{@code ManagedSRERole.compile(RoleDefinition)}）：当 {@code roleFactory} 非空时，
 * Core 会调用工厂拿到 {@code SRERole}，校验它的 {@code identifier()} 必须等于
 * {@code RoleDefinition.key().location()}，然后**照常**调用 applyCommonProfiles，
 * 最后把该实例交给 {@code TMMRoles.registerRole}。所以：
 * <ul>
 * <li>工厂里返回**完整配置好的 {@link EggRole}** ⇒ 上面那一长串 SRE 设置与两个重写全部保留；</li>
 * <li>{@code RoleDefinition} 里的 profile 字段**仍会生效**（Core 会再叠加上去），
 * 因此声明部分与工厂部分必须写成**一致的值**，两边都带上（工厂兜底、声明供 Core 目录/诊断使用）。</li>
 * </ul>
 *
 * <h2>出现概率 = 彩蛋局 15% × 本角色 30% ≈ 4.5%（2026-10-26 起与官方彩蛋同步）</h2>
 * 用户 2026-10-26 指示「用官方的注册方式，和官方同步」，因此角色**重新**做成
 * {@link EggRole}（与阿蒙 / 归途旅人 / 更好的义警同一个类），并**移除了
 * {@code setSpecialMapRole(CAN_JUMP)}**（原因见下面第 3 条）。
 *
 * <p>源 Mod 的开局概率判定是**分层**的（{@code InitModRolesMax.registerDynamic()}），
 * 每层都得过，写清楚以免下次再被「两次摇号 ⇒ (chance/10000)²」这类直觉骗到：
 *
 * <ol>
 * <li>{@code autoRoleMaxCount}（:569-585）遍历全部角色，但
 * <b>{@code instanceof EggRole} 直接 {@code continue}</b> —— 彩蛋角色在这一层**不摇号**；</li>
 * <li>彩蛋门（:343-352）：{@code players >= minPlayerForEggRoles}（默认 12）且
 * {@code random(0,100) <= chanceOfEggRoles}（默认 15）才开门。开门时对本局所有 {@code EggRole}
 * 调 {@code SRERole#getRoundMaxCount}（:1382-1388）摇一次 {@code spawnInfo.enableChance}
 * （本角色 3000 ⇒ 30%）；没开门就把它们的 {@code ROLE_MAX} 全部写成 0（:371-375）；</li>
 * <li>{@code applySpecialMapRoles}（:453-463）对 {@code isSpecialMapRole()} 的角色
 * **无条件**写 {@code ROLE_MAX = max(0, maxSpawn)} —— 不看概率、不看彩蛋门。
 * 所以<b>彩蛋角色绝不能同时挂 {@code setSpecialMapRole}</b>，否则前两层全部作废
 * （这也正是 2026-10-17 那版「每局都有长虹仙」的真因，比概率值本身影响大得多）；</li>
 * <li>{@code applySpecialVigilanteRoles}（:466-514）只处理 {@code ROLE_MAX > 0} 的特殊警长
 * （:472-478 先清零再收进候选），随后把候选**无条件**放回 {@code selected}
 * （:489 与 :498 两个分支都执行 {@code selected.add(role)}，:498 只是给 {@code chance == -1}
 * 的默认值留的分支）—— 这一层**不筛人**，只负责限流（{@code limit}）和 refreshable 二次。</li>
 * </ol>
 *
 * <p>净效果：{@code P ≈ 0.15 × 0.30 ≈ 4.5%}，且 12 人以上才可能。
 * 与官方彩蛋同一套机制（阿蒙 2500 ⇒ 3.75%；更好的义警 10 ⇒ 0.015%）；
 * 要「本局必出」把 3000 提到 10000，要更稀有就降到 10~500。
 *
 * <p>⚠️ 配置才是最终裁判：{@code applyRoleChanceFromConfig}（:606-618）每局开局都会用
 * {@code config/starrailexpress-spawninfo.json} 覆盖 {@code spawnInfo}
 * （{@code canSetSpawnInfoInConfig} 默认 true），所以改成彩蛋角色后**服务端**那份 json 里的
 * {@code xiaoyu:changhong_xian} 条目才是生效值 —— 只改代码常量不够。
 *
 * <h2>历史（不要照着旧结论改回去）</h2>
 * 7000（70%，最初的特殊警长）→ 200（2026-09-24 彩蛋）→ 5000（2026-10-17 对齐鬼眼）
 * → 3000（2026-10-24 「还是很高」）→ 2026-10-26 回到 {@link EggRole}。
 * 2026-10-16 曾以为「彩蛋角色会让概率低到不可控」而改回 {@link NormalRole}，
 * 实际算错的是第二道判定并不筛人，彩蛋门才是稀缺来源。
 *
 * 商店：重写 {@code getShopEntries()}（优先级最高；不要用 ShopContent.customEntries，
 * 源 Mod 在 SERVER_STARTED 会 clear 掉它）。毒箭定价 = 游侠价 75（RoleShopHandler.java:2408）。
 *
 * 被动【鱼跃龙门】：常驻跳跃提升 I（{@code setServerGameTickEvent}，SRERole.java:587），
 * **对局结束后必须清除**——见 {@link #clearRoundState(ServerPlayer)}，
 * 由 {@code AddonEvents} 的全局 tick 在「对局非进行中」时调用；同时清掉觉醒状态。
 *
 * ⚠️ 跳跃效果字段是 {@code MobEffects.JUMP}（本源 Mod 映射集里没有 JUMP_BOOST）。
 */
public final class AddonRoles {

    /** 长虹仙角色 id：xiaoyu:changhong_xian（path 全局唯一） */
    public static final net.minecraft.resources.ResourceLocation CHANGHONG_XIAN_ID =
            XiaoyuAddon.id("changhong_xian");

    /** 毒箭售价 —— 与源 Mod 游侠商店一致（75） */
    public static final int POISON_ARROW_PRICE = 75;

    /** 毒箭持有上限 —— 与源 Mod 游侠商店一致（背包里超过 2 根就不让买） */
    public static final int POISON_ARROW_MAX_HOLD = 2;

    /**
     * 刷新概率（**万分比**）= <b>3000</b>（本角色 30%）。
     *
     * <p>这是**彩蛋门内侧**的那一次摇号：{@code InitModRolesMax} 先按
     * 「人数 ≥ 12（{@code minPlayerForEggRoles}）+ 15%（{@code chanceOfEggRoles}）」决定本局开不开彩蛋，
     * 开门后才对本角色摇这个 30 万分比 ⇒ 净概率约 {@code 0.15 × 0.30 ≈ 4.5%}。
     *
     * <p>历史：7000（70%，最初的特殊警长）→ 200（2026-09-24 彩蛋）→ 5000（2026-10-17 对齐鬼眼）
     * → 3000（2026-10-24 用户「还是很高」）→ 2026-10-26 重新变回彩蛋角色，数值不变。
     *
     * <p>⚠️ 运行时以**服务端** {@code config/starrailexpress-spawninfo.json} 里
     * {@code xiaoyu:changhong_xian.enableChance} 为准（{@code applyRoleChanceFromConfig} 每局覆盖），
     * 这里只是首次写入的默认值；旧值由 {@link AddonSpawnInfoConfig} 的迁移表升级。
     */
    public static final int SPAWN_CHANCE_PER_TEN_THOUSAND = 3000;

    /**
     * 开门门槛：对局人数 ≥ 此值才可能刷出长虹仙 —— 对齐「鬼眼·杨间」的
     * {@code setDefaultEnableNeededPlayerCount(8)}。
     *
     * <p>写进 {@code spawnInfo.minEnabledPlayer}；源 Mod 的
     * {@code SRERole#getRoundMaxCount}（SRERole.java:1368-1374）在
     * {@code minEnabledPlayer >= 0} 时判定「人数 &lt; 门槛 ⇒ 本局不刷」。
     */
    public static final int NEED_PLAYER_COUNT = 8;

    /** 加强版长虹弓售价（用户 2026-09-15 定案：600） */
    public static final int PLUS_BOW_PRICE = 600;

    /** 公告颜色：长虹青 */
    private static final int ROLE_COLOR = 0x63E0FF;

    /** 被动【鱼跃龙门】效果时长（tick） */
    private static final int PASSIVE_JUMP_DURATION_TICKS = 20 * 60;
    /** 剩余时间低于该值时补一次 */
    private static final int PASSIVE_JUMP_REFRESH_THRESHOLD_TICKS = 20 * 5;

    /** 日月转轮·结束钟声音量（音效文件已按 -20 LUFS 归一化，1.0 = 正常听感不吵） */
    private static final float END_BELL_VOLUME = 1.0F;

    /**
     * 被动效果「由我们施加过」的玩家集合，用于对局结束时精确清除，
     * 不误删别人（地图/其他职业）给的跳跃效果。
     */
    private static final Set<UUID> PASSIVE_APPLIED = ConcurrentHashMap.newKeySet();

    /**
     * 被【日月转轮】跟随光环点亮过的玩家（施法者 UUID -> 目标 UUID 集合）。
     *
     * 唯一用途：长虹仙阵亡/进入旁观时，**精确撤掉我们点亮的那些人身上的发光**
     * （用户 2026-09-15：「阵亡后持续高亮的效果还在」，要求死后该效果消失）。
     * 不按半径乱清 —— 半径里可能有别的来源给的发光（例如游侠的光灵箭），不该被我们顺手抹掉。
     */
    private static final Map<UUID, Set<UUID>> AURA_LIT = new ConcurrentHashMap<>();

    /**
     * 最近一次【日月转轮】的释放时间（{@code level.getGameTime()}）。
     *
     * 为什么不用 RoleData 里的倒计时：玩家阵亡后职业 tick 可能不再执行，
     * 而「黑灯阵亡」判定恰恰发生在阵亡那一刻，所以用**绝对时间戳**记录，谁都不依赖。
     * 判定逻辑见 {@link #isWithinMoonSunWindow(ServerPlayer)}（窗口 = 20 秒）。
     */
    private static final Map<UUID, Long> CAST_AT = new ConcurrentHashMap<>();

    /** 角色实例（仅在 Core 事务提交后由 {@link #bindCommittedRolesIfReady} 回填）。 */
    public static SRERole CHANGHONG_XIAN;

    private static volatile boolean committedVerified;

    private AddonRoles() {
    }

    /**
     * habitrain v2 provider 的注册回调 —— 由 {@link HabitrainRoleProvider#register} 调用。
     *
     * <p><b>纯声明约束：</b>本方法运行在 Core 的 {@code ProviderRegistrationTransaction} 事务中，
     * 仅负责将 8 个角色的 {@link RoleDefinition} 递交给 {@code registrar}；不得在此处写入全局静态字段、
     * 挂载伴生职业、初始化继承表或写盘 {@code spawninfo}，避免事务失败回滚后留下半初始化状态。
     * 上述提交后副作用统一由 {@link #bindCommittedRolesIfReady(String)} 幂等执行。</p>
     */
    public static void registerViaHabitrain(RoleExtensionRegistrar registrar) {
        SRERole stagedChanghong = registrar.add(definition());
        XiaoyuAddon.LOGGER.info("[xiaoyu] 长虹仙声明已提交（待 Core 事务提交）: {} （技能 {} 个）",
                stagedChanghong == null ? CHANGHONG_XIAN_ID : stagedChanghong.identifier(),
                AddonSkills.skillSpecs().size());

        YaqiRoles.register(registrar);
        TaiyuanRoles.register(registrar);
        YouhunRoles.register(registrar);
        HuangRoles.register(registrar);
        GaoxiaodiRoles.register(registrar);
        JiuhuRoles.register(registrar);
    }

    /**
     * 在 Core 事务提交后幂等绑定 8 个全局职业引用、验证技能注册完整性并同步伴生/配置文件。
     *
     * @return {@code true} 表示全部 8 个职业与声明技能均已就绪并完成绑定；{@code false} 表示尚未提交或不完整
     */
    public static synchronized boolean bindCommittedRolesIfReady(String phase) {
        if (committedVerified
                && CHANGHONG_XIAN != null && YaqiRoles.YAQI != null
                && TaiyuanRoles.TAIYUAN != null && YouhunRoles.YOUHUN != null
                && HuangRoles.HUANG != null && HuangRoles.THRALL != null
                && GaoxiaodiRoles.GAOXIAODI != null && JiuhuRoles.JIUHU != null) {
            JiuhuRoles.excludeFromJebModifier();
            AddonSpawnInfoConfig.ensureEntry();
            return true;
        }
        List<String> missingRoles = collectMissingRoles();
        if (!missingRoles.isEmpty()) {
            return false;
        }
        List<String> missingSkills = collectMissingSkills();
        if (!missingSkills.isEmpty()) {
            return false;
        }
        bindCommittedFields();
        JiuhuRoles.excludeFromJebModifier();
        InheritedSkills.bootstrap();
        HuangRoles.bindCompanion();
        AddonSpawnInfoConfig.ensureEntry();
        committedVerified = true;
        XiaoyuAddon.LOGGER.info(
                "[xiaoyu] Core 提交后职业绑定与技能冒烟校验通过 (phase={}): 8 个职业与技能全部就绪，当前职业总数={}",
                phase, TMMRoles.ROLES.size());
        return true;
    }

    /**
     * 用于 {@code SERVER_STARTING} / {@code SERVER_STARTED} / {@code CLIENT_STARTED} 的显式校验：
     * 若事务曾回滚或技能未提交，清晰报错并拒绝写入半吊子状态，保留重试可能。
     */
    public static synchronized boolean verifyCommittedOrLogError(String phase) {
        if (bindCommittedRolesIfReady(phase)) {
            return true;
        }
        List<String> missingRoles = collectMissingRoles();
        List<String> missingSkills = collectMissingSkills();
        XiaoyuAddon.LOGGER.error(
                "[xiaoyu] Core 职业扩展自检失败 (phase={})：未提交职业={}，未就绪技能={}；已跳过伴生挂载与 spawninfo 写入",
                phase, missingRoles, missingSkills);
        return false;
    }

    private static List<String> collectMissingRoles() {
        List<String> missing = new ArrayList<>();
        checkRolePresent(CHANGHONG_XIAN_ID, missing);
        checkRolePresent(YaqiRoles.YAQI_ID, missing);
        checkRolePresent(TaiyuanRoles.TAIYUAN_ID, missing);
        checkRolePresent(YouhunRoles.YOUHUN_ID, missing);
        checkRolePresent(HuangRoles.HUANG_ID, missing);
        checkRolePresent(HuangRoles.THRALL_ID, missing);
        checkRolePresent(GaoxiaodiRoles.GAOXIAODI_ID, missing);
        checkRolePresent(JiuhuRoles.JIUHU_ID, missing);
        return missing;
    }

    private static void checkRolePresent(net.minecraft.resources.ResourceLocation id, List<String> missing) {
        if (TMMRoles.ROLES.get(id) == null) {
            missing.add(id.toString());
        }
    }

    private static List<String> collectMissingSkills() {
        List<String> missing = new ArrayList<>();
        checkSkillCount(CHANGHONG_XIAN_ID, AddonSkills.skillSpecs().size(), missing);
        checkSkillCount(YaqiRoles.YAQI_ID, AddonSkills.skillSpecsForYaqi().size(), missing);
        checkSkillCount(TaiyuanRoles.TAIYUAN_ID, TaiyuanSkills.specs().size(), missing);
        checkSkillCount(HuangRoles.HUANG_ID, WanyeBloodMechanic.skillSpecs().size(), missing);
        checkSkillCount(HuangRoles.THRALL_ID, HuangThrallSkills.skillSpecs().size(), missing);
        checkSkillCount(GaoxiaodiRoles.GAOXIAODI_ID, GaoxiaodiRoles.skillSpecs().size(), missing);
        checkSkillCount(JiuhuRoles.JIUHU_ID, JiuhuSkills.specs().size(), missing);
        return missing;
    }

    private static void checkSkillCount(net.minecraft.resources.ResourceLocation id, int expected, List<String> missing) {
        int actual = io.wifi.starrailexpress.api.RoleSkill.getDefinitions(id).size();
        if (actual < expected) {
            missing.add(id + "(" + actual + "/" + expected + ")");
        }
    }

    private static void bindCommittedFields() {
        CHANGHONG_XIAN = TMMRoles.ROLES.get(CHANGHONG_XIAN_ID);
        YaqiRoles.YAQI = TMMRoles.ROLES.get(YaqiRoles.YAQI_ID);
        TaiyuanRoles.TAIYUAN = TMMRoles.ROLES.get(TaiyuanRoles.TAIYUAN_ID);
        YouhunRoles.YOUHUN = TMMRoles.ROLES.get(YouhunRoles.YOUHUN_ID);
        HuangRoles.HUANG = TMMRoles.ROLES.get(HuangRoles.HUANG_ID);
        HuangRoles.THRALL = TMMRoles.ROLES.get(HuangRoles.THRALL_ID);
        GaoxiaodiRoles.GAOXIAODI = TMMRoles.ROLES.get(GaoxiaodiRoles.GAOXIAODI_ID);
        JiuhuRoles.JIUHU = TMMRoles.ROLES.get(JiuhuRoles.JIUHU_ID);
    }

    /** 角色 key（Core 侧身份）：xiaoyu:changhong_xian */
    public static RoleKey key() {
        return RoleKey.of(CHANGHONG_XIAN_ID);
    }

    /**
     * 构造本角色的托管声明。
     *
     * <p>声明里的 profile 值必须与 {@link #buildRole()} 工厂里设置的 SRE 值**保持一致**：
     * Core 会在拿到工厂实例后继续 applyCommonProfiles 叠加这些字段。
     *
     * <p>技能在**同一次** {@code skills(...)} 调用里全部传入 —— 一手核对 Core 字节码
     * {@code RoleExtensionRegistry.registerSkills(...)} 末尾调用的是
     * {@code RoleSkill.register(ResourceLocation, Definition...)}，而 SRE 的实现是
     * {@code UNIFIED_SKILLS.put(role, List.copyOf(skills))}，即**整体替换**。
     * 分两次注册会丢掉前一次（与 SKILL.md 第 6.8 条同一个坑）。
     */
    public static RoleDefinition definition() {
        List<RoleSkillSpec> skillSpecs = AddonSkills.skillSpecs();

        return RoleDefinition.builder(CHANGHONG_XIAN_ID)
                // ---------- 展示：颜色 / 心情 / 文案键 ----------
                .presentation(RolePresentation.builder()
                        .color(ROLE_COLOR)
                        .moodType(SRERole.MoodType.REAL)
                        // 文案键沿用源 Mod 的固定格式（见 README §2 的表格），
                        // 值已在 assets/xiaoyu/lang/{zh_cn,en_us}.json
                        .nameKey("announcement.star.role.changhong_xian")
                        .descriptionKey("info.screen.roleid.changhong_xian")
                        .simpleDescriptionKey("info.screen.roleid.changhong_xian.simple")
                        .objectivesKey("announcement.star.goals.changhong_xian")
                        .build())
                // ---------- 阵营：乘客(好人) + 警长阵营 ----------
                .faction(RoleFactionProfile.builder()
                        .innocent()
                        .notNeutral()
                        .vigilanteTeam()
                        .build())
                // ---------- 刷新：官方彩蛋角色（EggRole）/ 每局 1 个 / 至少 8 人 ----------
                // 彩蛋身份不在这里声明：它由工厂返回的 EggRole 决定（RoleSpawnProfile 没有对应字段）。
                .spawn(RoleSpawnProfile.builder()
                        .defaultMax(1)
                        .enableChance(SPAWN_CHANCE_PER_TEN_THOUSAND)
                        .needPlayerCount(NEED_PLAYER_COUNT)
                        .maxPlayerCount(-1)
                        .build())
                // ---------- 兼容性：金币可见（⚠️ 不要加 specialMapRole，见类注释第 3 条） ----------
                .compatibility(RoleCompatibilityProfile.builder()
                        .canSeeCoin()
                        .canBeRandomed(false)
                        .build())
                // ---------- 可见性：不给 canUseInstinct（2026-11-09 用户定案：觉醒期才解锁本能） ----------
                // ---------- 冲刺 / 计时（对齐警长阵营：false） ----------
                .maxSprintTime(TMMRoles.CIVILIAN_MAX_SPRINT_TICKS)
                .canSeeTime(false)
                // ---------- 技能：一次性全量传入（整体替换语义） ----------
                .skills(skillSpecs.toArray(new RoleSkillSpec[0]))
                // ---------- 工厂：返回完整配置的 EggRole（见类注释） ----------
                .roleFactory(AddonRoles::buildRole)
                .build();
    }

    /**
     * {@code RoleDefinition.RoleFactory} 的实现：造出**完整配置**的 {@link EggRole}。
     *
     * <p>必须满足两条 Core 的硬校验（一手核对 {@code ManagedSRERole.compile} 字节码）：
     * <ol>
     * <li>不得返回 {@code null}，否则抛 {@code IllegalStateException}；</li>
     * <li>{@code role.identifier()} 必须等于 {@code definition.key().location()}，
     * 否则抛 {@code IllegalStateException}。</li>
     * </ol>
     *
     * <p>⚠️ 工厂里**不能**做注册副作用（不注册物品/实体/事件），它只负责构造对象。
     */
    private static SRERole buildRole(RoleDefinition definition) {
        if (CHANGHONG_XIAN != null) {
            // 理论不会发生（Core 只回调一次），但重复构造会污染 TMMRoles，这里直接复用。
            return CHANGHONG_XIAN;
        }

        // 官方彩蛋角色（EggRole）：与阿蒙 / 归途旅人 / 更好的义警同一个类。
        // 作用只有一个 —— 让 InitModRolesMax.autoRoleMaxCount 跳过本角色（:576-577），
        // 从而改由「彩蛋门（≥12 人 + 15%）→ 摇本角色概率」这条链路决定是否刷新，
        // 且 EggRole#canBeRandomed 在未开彩蛋局时返回 false（别的角色也随机不到它）。
        return new EggRole(
                CHANGHONG_XIAN_ID,
                ROLE_COLOR,                      // 公告颜色：长虹青
                true,                            // isInnocent    —— 乘客（好人）阵营
                false,                           // canUseKiller  —— 无杀手能力
                SRERole.MoodType.REAL,
                TMMRoles.CIVILIAN_MAX_SPRINT_TICKS,
                false                            // canSeeTime    —— 对齐警长阵营（游侠/治安官均为 false）
        ) {
            /**
             * 初始物品：只有长虹弓（**不再给左轮**）。
             *
             * 「阵亡掉落左轮」仿照源 Mod 游侠，走**物品驱动**而不是初始物品：
             * 长虹弓 implements {@code SREItemProperties.DropRevolverWhenDead}，于是源 Mod 的统一死亡逻辑
             * {@code org.agmas.noellesroles.init.events.NRDeathEvents:752-760}
             * <pre>
             * int dropCount = MCItemsUtils.clearItem(player, t -&gt;
             *         t.getItem() instanceof DropRevolverWhenDead || t.is(TMMItems.REVOLVER) || ...);
             * while (dropCount &gt; 0) { player.drop(TMMItems.REVOLVER.getDefaultInstance(), false); dropCount--; }
             * </pre>
             * 会在该角色阵亡时把弓清除，并在原地掉出一把左轮手枪 —— 与游侠的效果一致
             * （游侠另外还有一段硬编码分支 {@code NRDeathEvents:818-826} 清 bow/crossbow 换左轮，那是职业专属代码，
             * 第三方附属 Mod 无法复用；物品标记接口才是公开且可移植的路径）。
             */
            @Override
            public List<ItemStack> getDefaultItems() {
                return List.of(new ItemStack(AddonItems.CHANGHONG_BOW));
            }

            /** 专属商店：毒箭（价格与游侠一致）+ 加强版长虹弓 */
            @Override
            public List<ShopEntry> getShopEntries() {
                List<ShopEntry> entries = new ArrayList<>();
                entries.add(new ShopEntry(
                        AddonItems.poisonArrow(),
                        POISON_ARROW_PRICE,
                        dev.doctor4t.wathe.util.ShopEntry.Type.WEAPON) {
                    @Override
                    public boolean onBuy(Player player) {
                        int owned = SREItemUtils.countItem(player, Items.TIPPED_ARROW);
                        if (owned >= POISON_ARROW_MAX_HOLD) {
                            return false;
                        }
                        return SREItemUtils.insertStackInFreeSlot(player, AddonItems.poisonArrow());
                    }
                });
                // ② 加强版长虹弓（600 金币，用户 2026-09-15 定案）：
                //    附魔 力量 III / 多重射击 I / 冲击 II；与毒箭共用同一套源 Mod 商店与金币机制
                //    （ShopEntry + 商店界面的扣款，onBuy 只负责把物品塞进背包）。
                entries.add(new ShopEntry(
                        AddonItems.changhongBowPlus(),
                        PLUS_BOW_PRICE,
                        dev.doctor4t.wathe.util.ShopEntry.Type.WEAPON) {
                    @Override
                    public boolean onBuy(Player player) {
                        ItemStack bow = player == null
                                ? AddonItems.changhongBowPlus()
                                : AddonItems.changhongBowPlus(player.registryAccess());
                        return SREItemUtils.insertStackInFreeSlot(player, bow);
                    }
                });
                return entries;
            }
        }
                .setVigilanteTeam(true)                        // 警长阵营
                .setCanPickUpRevolver(false)                   // 警长阵营不捡枪
                .setCanAutoAddMoney(true)                      // 被动收入（对齐游侠）
                .setCanKillWithBowAndCrossbow(true)            // 允许用弓/弩/箭击杀（对齐游侠）
                // 2026-11-09（用户定案）：长虹仙的本能「默认锁死，觉醒技解锁，效果结束再锁回去」。
                // 这里**不**给 canUseInstinct —— 源头就不给，免得她平时也能按本能；
                // 觉醒期间的需求由客户端 XiaoyuInstincts 每 tick 临时解锁（只动客户端镜像，服务端定义不变）。
                // 觉醒期的绿色透视框与本开关无关：那是 OBSERVER_HIGHLIGHT_EVENT 回调，只认 isAwakenActive()。
                .setAllInstinctType(io.wifi.starrailexpress.api.InstinctType.NONE)
                .setCanSeeCoin(true)
                .setCanBeRandomedByOtherRoles(false)
                .setSpecialVigilante(true)                     // 特殊警长（对齐游侠）
                // 刷新概率（万分比）= 3000 ⇒ 彩蛋门内侧的 30%（净 ≈4.5%，且需 ≥12 人）。
                .setDefaultEnableChance(SPAWN_CHANCE_PER_TEN_THOUSAND)
                // 人数门槛 = 8（彩蛋门本身已要求 12 人，这里只是更严格的兜底）。
                .setDefaultEnableNeededPlayerCount(NEED_PLAYER_COUNT)
                // 「一局只刷新一次」：特殊警长的二次刷新必须关掉（refreshable=false），
                // 否则 applySpecialVigilanteRoles 会在同局再塞一份。每局上限本身由
                // setDefaultMax(1) 写进 spawnInfo.maxSpawn（config/starrailexpress-spawninfo.json 里可改）。
                .setRefreshableSpecialVigilante(1000, false)
                // ⚠️ 不要加 setSpecialMapRole：applySpecialMapRoles（InitModRolesMax:453-463）
                // 会对特殊地图角色**无条件**写回 ROLE_MAX = maxSpawn，绕过彩蛋门与概率摇号 ——
                // 2026-10-17 那版「每局都能刷出长虹仙」就是这个原因，不是概率值的问题。
                .setRoleData(ChanghongXianRoleData::new)
                .setDefaultMax(1)
                .setServerGameTickEvent(AddonRoles::tickChanghongXian);
    }

    /**
     * 被动【鱼跃龙门】：常驻跳跃提升 I。
     * 只在「效果不存在」或「剩余时间不足」时补一次，不做每 tick 重复施加。
     * 同时负责觉醒技【长虹贯日】的倒计时。
     */
    private static void tickChanghongXian(ServerPlayer player, SREGameWorldComponent gameWorld) {
        if (player == null) {
            return;
        }
        // 阵亡/旁观后收尾（用户 2026-09-15）：源 Mod 的阵亡 = 变旁观者、血量还在，
        // 所以单靠 !isAlive() 挡不住 —— 必须显式判 isSpectator，否则光环会继续点亮周围人
        // （实机现象：「阵亡后持续高亮的效果还在」），觉醒的绿色描边也会一直留在客户端。
        if (!player.isAlive() || player.isSpectator()) {
            clearSpectatorState(player);
            return;
        }
        MobEffectInstance jump = player.getEffect(MobEffects.JUMP);
        if (jump == null || jump.getDuration() < PASSIVE_JUMP_REFRESH_THRESHOLD_TICKS) {
            player.addEffect(new MobEffectInstance(
                    MobEffects.JUMP,
                    PASSIVE_JUMP_DURATION_TICKS,
                    0,        // 跳跃提升 I
                    false,
                    false,
                    true));
            EffectOwnershipApi.claim(player, MobEffects.JUMP, AddonRoundCleanup.OWNER_CHANGHONG_PASSIVE);
            PASSIVE_APPLIED.add(player.getUUID());
        }

        // 觉醒技倒计时：只在剩余时间变化到 10 tick 的整数倍或结束时同步，避免每 tick 刷包
        ChanghongXianRoleData data = RoleData.getNullable(ChanghongXianRoleData.class, player);
        if (data != null && data.isAwakenActive()) {
            boolean stillActive = data.tickAwaken();
            if (!stillActive || data.getAwakenTicks() % 10 == 0) {
                data.sync();
            }
        }

        // 【日月转轮】20 秒窗口倒计时（客户端据此画旋转时钟；同步节奏同上）
        if (data != null && data.isMoonSunWindowActive()) {
            boolean stillOpen = data.tickMoonSunWindow();
            if (!stillOpen) {
                // 窗口**结束**的瞬间：全服逐人播放钟声（避免 level.playSound 16 格截断）
                for (ServerPlayer listener : player.serverLevel().players()) {
                    listener.playNotifySound(
                            AddonSounds.MOON_SUN_END_BELL, SoundSource.PLAYERS, END_BELL_VOLUME, 1.0F);
                }
            }
            if (!stillOpen || data.getMoonSunWindowTicks() % 10 == 0) {
                data.sync();
            }
        }

        // 【日月转轮】跟随光环（用户 2026-09-15）：10 秒内每 tick 给身边 5 格内的玩家续发光
        if (data != null && data.isGlowAuraActive()) {
            applyMoonSunAura(player);
            if (!data.tickGlowAura() || data.getGlowAuraTicks() % 10 == 0) {
                data.sync();
            }
        }
    }

    /**
     * 开启【日月转轮】的跟随光环（用户 2026-09-15 改定：一次性发光 → 持续性光环）。
     *
     * 施放后 {@code AddonSkills.GLOW_AURA_TICKS}（10 秒）内，长虹仙走到哪，身边
     * {@code AddonSkills.GLOW_RADIUS} 格内的玩家就被点亮 {@code AddonSkills.GLOW_DURATION_TICKS}（5 秒）。
     * 本方法同时**立刻施加一次**（施放瞬间即见效）。
     *
     * @return 本次点亮的人数（技能日志里的「透视人数」）
     */
    public static int startMoonSunAura(ServerPlayer player) {
        if (player == null || !player.isAlive()) {
            return 0;
        }
        ChanghongXianRoleData data = RoleData.getNullable(ChanghongXianRoleData.class, player);
        if (data == null) {
            return 0;
        }
        data.startGlowAura(AddonSkills.GLOW_AURA_TICKS);
        data.sync();
        return applyMoonSunAura(player);
    }

    /**
     * 光环的一次施加：给身边 {@code GLOW_RADIUS} 格内（不含自己、不含旁观者）的玩家续上 5 秒发光。
     *
     * 只有目标身上的发光**剩余时间低于** {@code GLOW_REFRESH_THRESHOLD_TICKS}（4 秒）时才续，
     * 否则每 tick 无脑 addEffect 会变成每目标每 tick 一个效果包。
     *
     * @return 本次实际续期的人数
     */
    private static int applyMoonSunAura(ServerPlayer player) {
        double radiusSqr = AddonSkills.GLOW_RADIUS * AddonSkills.GLOW_RADIUS;
        Set<UUID> lit = AURA_LIT.computeIfAbsent(player.getUUID(), k -> ConcurrentHashMap.newKeySet());
        int refreshed = 0;
        for (ServerPlayer target : player.serverLevel().players()) {
            if (target == player || !target.isAlive() || target.isSpectator()) {
                continue;   // 自己不上框（用户要的是「给别人发光」）
            }
            if (target.distanceToSqr(player) > radiusSqr) {
                continue;
            }
            MobEffectInstance glow = target.getEffect(MobEffects.GLOWING);
            if (glow != null && glow.getDuration() >= AddonSkills.GLOW_REFRESH_THRESHOLD_TICKS) {
                continue;
            }
            target.addEffect(new MobEffectInstance(MobEffects.GLOWING,
                    AddonSkills.GLOW_DURATION_TICKS, 0, false, false, true));
            EffectOwnershipApi.claim(target, MobEffects.GLOWING, AddonRoundCleanup.OWNER_CHANGHONG_AURA);
            lit.add(target.getUUID());
            refreshed++;
        }
        return refreshed;
    }

    /**
     * 停止【日月转轮】跟随光环，并**立刻撤掉我们已经点亮的那些玩家身上的发光**
     * （用户 2026-09-15：长虹仙阵亡后不应再有「持续高亮」残留）。
     *
     * 只清 {@link #AURA_LIT} 里记录过的 UUID，不按半径乱清（半径里可能有别人给的发光）。
     * 未开光环时是空操作。
     *
     * @return 是否真的停掉了东西（光环在跑，或撤掉过高亮）
     */
    public static boolean stopMoonSunAura(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        boolean changed = false;
        Set<UUID> lit = AURA_LIT.remove(player.getUUID());
        if (lit != null && !lit.isEmpty()) {
            for (ServerPlayer target : player.serverLevel().players()) {
                if (lit.contains(target.getUUID())) {
                    EffectOwnershipApi.releaseAndRemoveIfOwned(
                            target, MobEffects.GLOWING, AddonRoundCleanup.OWNER_CHANGHONG_AURA);
                }
            }
            changed = true;
        }
        ChanghongXianRoleData data = RoleData.getNullable(ChanghongXianRoleData.class, player);
        if (data != null && data.isGlowAuraActive()) {
            data.clearGlowAura();
            data.sync();
            changed = true;
        }
        return changed;
    }

    /**
     * 长虹仙阵亡（含源 Mod 的「变旁观者」式阵亡）或进入旁观后的收尾：
     * 停跟随光环并撤掉高亮，同时清掉觉醒 / 20 秒窗口倒计时 ——
     * 否则客户端会一直描绿框、画时钟（倒计时没人再递减了）。
     *
     * ⚠️ 不动 {@link #isWithinMoonSunWindow} 用的绝对时间戳，也不碰
     * {@code AddonEvents} 的「黑灯阵亡 → 破暗之光」链路（那条链用户要求保持不变）。
     */
    public static void clearSpectatorState(ServerPlayer player) {
        stopMoonSunAura(player);
        ChanghongXianRoleData data = RoleData.getNullable(ChanghongXianRoleData.class, player);
        if (data == null) {
            return;
        }
        boolean changed = false;
        if (data.isAwakenActive()) {
            data.clearAwaken();
            changed = true;
        }
        if (data.isMoonSunWindowActive()) {
            data.clearMoonSunWindow();
            changed = true;
        }
        if (changed) {
            data.sync();
        }
    }

    /** 记录一次【日月转轮】释放 —— 开启 20 秒「黑灯阵亡」判定窗口（条件一）。 */
    public static void markMoonSunCast(ServerPlayer player) {
        if (player != null) {
            CAST_AT.put(player.getUUID(), player.level().getGameTime());
        }
    }

    /**
     * 该玩家是否处于「按下技能键之后的 20 秒内」（黑灯阵亡判定的条件一）。
     *
     * 用绝对时间戳判定，因此玩家在窗口内**阵亡那一刻**依然成立 —— 不依赖职业 tick 是否还在跑
     * （阵亡后职业 tick 可能已停止，这正是不能只用 RoleData 倒计时的原因）。
     */
    public static boolean isWithinMoonSunWindow(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        Long castAt = CAST_AT.get(player.getUUID());
        if (castAt == null) {
            return false;
        }
        long elapsed = player.level().getGameTime() - castAt;
        return elapsed >= 0L && elapsed <= ChanghongXianRoleData.MOON_SUN_WINDOW_TICKS;
    }

    /** 是否还有本对局遗留下来、需要在结束后清理的追踪状态（供全局 tick 廉价短路）。 */
    public static boolean hasTrackedPassive() {
        // 只判 PASSIVE_APPLIED 会漏：日月光环（AURA_LIT）和黑灯窗口时间戳（CAST_AT）不经过被动，
        // 对局结束时如果只有这两样在，旧写法直接短路 → 玩家身上的发光永远不会被撤（2026-10-24）。
        return !PASSIVE_APPLIED.isEmpty() || !AURA_LIT.isEmpty() || !CAST_AT.isEmpty();
    }

    /**
     * 清除本局的临时状态（对局结束时由全局 tick 调用）：
     * <ol>
     * <li>被动【鱼跃龙门】的跳跃效果 —— 保证对局结束后不残留；</li>
     * <li>觉醒技【长虹贯日】的剩余时间 —— 避免觉醒状态残留到下一局；</li>
     * <li>万业真血的名额名单（{@link HuangRoleData#clearBloodTargets()}）—— 开局必擦，防旧名单串局。</li>
     * </ol>
     *
     * @return 是否真的清掉了东西
     */
    public static boolean clearRoundState(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        boolean changed = false;

        if (PASSIVE_APPLIED.remove(player.getUUID())) {
            EffectOwnershipApi.releaseAndRemoveIfOwned(
                    player, MobEffects.JUMP, AddonRoundCleanup.OWNER_CHANGHONG_PASSIVE);
            changed = true;
        }

        ChanghongXianRoleData data = RoleData.getNullable(ChanghongXianRoleData.class, player);
        if (data != null && data.isAwakenActive()) {
            data.clearAwaken();
            data.sync();
            changed = true;
        }

        if (data != null && data.isMoonSunWindowActive()) {
            data.clearMoonSunWindow();
            data.sync();
            changed = true;
        }

        if (data != null && data.isGlowAuraActive()) {
            changed |= stopMoonSunAura(player);
        }

        if (CAST_AT.remove(player.getUUID()) != null) {
            changed = true;
        }

        // 万业真血的「一局两次」名额（HuangRoleData#bloodTargets）：正常换局时官方会整本重建
        // 职业数据，这里再显式清一次，防止回放倒带 / 数据未重建等路径把旧名单带进新一局
        // （2026-12-09 自检发现的死方法，清空即同步，空表不会发包）。
        HuangRoleData huang = RoleData.getNullable(HuangRoleData.class, player);
        if (huang != null && huang.getBloodUsed() > 0) {
            huang.clearBloodTargets();
            changed = true;
        }

        return changed;
    }

    public static void clearAll() {
        PASSIVE_APPLIED.clear();
        AURA_LIT.clear();
        CAST_AT.clear();
    }
}
