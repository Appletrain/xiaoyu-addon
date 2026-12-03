package net.xiaoyu.addon.role.behavior;

import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.api.TMMRoles;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import org.agmas.noellesroles.content.effects.TimeStopEffect;
import org.agmas.noellesroles.game.roles.killer.imitator.ImitatorPlayerComponent;
import org.agmas.noellesroles.game.roles.killer.imitator.ImitatorSkillRegistry;
import org.agmas.noellesroles.role.touhou.RedHouseRoles;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiFunction;

/**
 * 「可继承技能」门禁表 —— 万法符（复制）与万业真血（继承）共用的一张表。
 *
 * <h2>为什么是「门禁」而不是「复制」</h2>
 * 2026-10-31 用户定案原话：「继承源角色技能其实等于模仿者复制了别人的技能，
 * 这样实际不是真正的继承或者复制，而是他本来就有这个技能，只有通过了门禁才能解锁，
 * 而这个门禁就是复制或者说是继承」。
 *
 * <p>技术依据：官方模仿者的 {@link ImitatorSkillRegistry} 里每个技能的
 * {@code executeXxx} 实现**都不检查施放者自己的职业**（executeRecaller / executeStar /
 * executeVeteran / executeBoxer 均如此），它只认「传进来的 roleId + 施放者」。
 * 所以任何角色都能通过它施放这些技能，缺的只是一个「你有没有资格」的门禁。
 *
 * <h2>2026-11-01 16:15 用户定案：卡池与模仿者同步，只留两种来源</h2>
 * 原话：「卡池的和模仿者同步吧，也不要做什么切换职业了，都用模仿者的代码，
 * 我发现复制技能有很多bug，就是你之前给的3个问题，都找不到好的解决方案」。
 *
 * <p>于是删掉了两种「看起来能扩池子、实际修不完」的做法：
 * <ul>
 *   <li><b>通用桥</b>（取第三方职业的 {@code RoleSkill.Definition.handler()} 代放）：
 *       一半的 handler 第一行就自检职业，另一半依赖自己组件的 tick 维护的状态，
 *       还有一批根本不走 {@code RoleSkill}（旧式 {@code AbilityHandler} / 客户端包）——
 *       这三类没有通用解，只能逐个写适配器。</li>
 *   <li><b>临时换职业施放</b>（把玩家职业在内存里换成来源职业再调 handler）：
 *       只对「同一调用栈内瞬间完成」的技能有效，持续型/延迟型换回即失效，
 *       而且会跟胜负判定抢职业状态。</li>
 * </ul>
 *
 * <p>所以现在只有两条来源，都是「谁都能放」的实现：
 * <ol>
 *   <li><b>模仿者白名单</b>（{@link ImitatorSkillRegistry#isImitatable}）：官方 18 个角色。</li>
 *   <li><b>自写适配器</b>（{@link #register}）：技能实现由我们自己调官方 API 完成，
 *       目前只有「女仆咲夜 时停」一条（直接调 {@code TimeStopEffect.tryTriggerStart}，
 *       不经过任何职业自检）。</li>
 * </ol>
 *
 * <p>以后要加技能，只有一条路：在 {@link #bootstrap()} 里 {@code register(...)} 写一份适配器
 * （调官方现成的 API，不碰别人职业的组件状态）。{@link ImitatorSkillRegistry} 白名单里的角色
 * 自动生效，不用登记。
 */
public final class InheritedSkills {

    /** 施放结果 —— 语义与模仿者的 {@code SkillResult} 一一对应。 */
    public enum Result {
        /** 技能生效：调用方可以扣物品/进冷却。 */
        SUCCESS,
        /** 技能内部已处理（如召回者的标记阶段）：不扣、不进冷却。 */
        HANDLED,
        /** 条件不满足：不扣、不进冷却。 */
        FAIL
    }

    /**
     * 一次施放的结果 + 这次实际该进多少冷却。
     *
     * @param result        结果
     * @param cooldownTicks 成功时的冷却（tick）；失败/已处理时为 0，调用方不要写冷却
     * @param toggle        这次放的是不是「开关型」技能（再按一次是收招）。
     *                      开关型**不能进冷却**，否则第二下会被自己挡住 ——
     *                      官方管线对 toggleable 的处理也是「冷却中仍允许施放，用于关闭」
     *                      （{@code RoleSkill.java:570-576}）。
     *                      现在没有桥接来源了，这个字段恒为 false，保留是为了以后加开关型适配器。
     */
    public record Outcome(Result result, int cooldownTicks, boolean toggle) {

        /** 普通（非开关型）技能的结果。 */
        public Outcome(Result result, int cooldownTicks) {
            this(result, cooldownTicks, false);
        }
    }

    /**
     * 一条可解锁技能。
     *
     * @param cooldownTicks 冷却（tick）—— 供 HUD/提示展示的「代表性冷却」，真实冷却看 {@link Outcome}
     * @param needsText     是否需要玩家输入一段文本（目前没有自带适配器的文本技能，
     *                      电报员/广播员走模仿者的 {@code executeMessage}）
     * @param cast          真正的施放入口
     */
    public record Skill(int cooldownTicks, boolean needsText,
                        BiFunction<ServerPlayer, String, Outcome> cast) {
    }

    /** 模仿者表里没有、但我们自己补了施放实现的技能（目前只有女仆时停）。 */
    private static final Map<ResourceLocation, Skill> EXTRA = new LinkedHashMap<>();

    private InheritedSkills() {
    }

    /**
     * 注册一条「模仿者表之外」的可解锁技能（自写施放逻辑）。
     *
     * <p>注意：这是**进程级**静态表，注册一次即可（放在角色注册完成后的初始化里）；
     * 不要在对局里注册，也不要保存玩家状态。
     *
     * <p>写适配器的前提：技能背后有**官方现成 API** 可以直接调，且不依赖施放者本人的职业状态
     * （{@code TimeStopEffect.tryTriggerStart} 就是这种）。如果某个技能只能通过「扮演那个职业」
     * 触发，那就不接 —— 2026-11-01 定案不再为它写换职业/状态伪造的补丁。
     */
    public static void register(ResourceLocation roleId, int cooldownTicks, boolean needsText,
                                BiFunction<ServerPlayer, String, Outcome> cast) {
        EXTRA.put(roleId, new Skill(cooldownTicks, needsText, cast));
    }

    /**
     * 登记所有可复制/可继承的技能 —— 在角色注册入口显式调用一次（进程级）。
     *
     * <p>为什么用显式方法而不是静态块：这些类挂在源 Mod 的角色初始化链上，
     * 放这里注册顺序可读，也方便以后加「满足条件才解锁」的技能。
     *
     * <p>⚠️ 这一步只登记「门禁 + 施放入口」，不改任何角色的技能表：
     * 万法符复制、万业真血继承在运行时查 {@link #EXTRA} / 模仿者白名单就会自动认到。
     */
    public static void bootstrap() {
        // ── 自写适配器：女仆咲夜时停 ────────────────────────────────
        // 时停 5 秒、冷却 240 秒 —— 与官方注册同参
        // （ModRolesInitialEventRegister:1217-1227；时长 20*5、cooldownSeconds(240)）。
        // 施放者不必是咲夜：TimeStopEffect.triggerStart 会先把施放者本人加进 canMovePlayers
        // （TimeStopEffect.java:82-83），所以持符者能自由行动，这层判断不用我们补。
        register(RedHouseRoles.MAID_SAKUYA_ID, 240 * 20, false, (player, text) -> {
            if (player.getCooldowns().isOnCooldown(Items.CLOCK)) {
                return new Outcome(Result.FAIL, 0);   // 官方同款门禁：钟类道具占着冷却时不给放
            }
            boolean started = TimeStopEffect.tryTriggerStart(player, 20 * 5,
                    Component.translatable("title.maid_sakuya.timestopper")
                            .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
            // 已经在时停里 → 不扣符、不进冷却
            return started ? new Outcome(Result.SUCCESS, 240 * 20) : new Outcome(Result.FAIL, 0);
        });
    }

    /** 这个职业有没有可解锁的技能实现（够不够资格被复制/继承）。 */
    public static boolean isUnlockable(ResourceLocation roleId) {
        return roleId != null
                && (EXTRA.containsKey(roleId) || ImitatorSkillRegistry.isImitatable(roleId));
    }

    public static boolean isUnlockable(SRERole role) {
        return role != null && isUnlockable(role.identifier());
    }

    /**
     * 可以被「复制/继承」的目标：好人阵营、非警长、且我们有它的技能实现。
     *
     * <p>警长被排除是用户定案（2026-10-31 三轮：「复制目标不包括警长」，
     * 2026-11-01 又确认了一次「复制是能复制平民阵营的，不是警阵营，继承也一样」），
     * 理由与万业真血一致：警长有按钮技能，复制过去会与警长机制打架。
     */
    public static boolean isInheritable(SRERole role) {
        return role != null
                && role.isInnocent()
                && !role.isVigilanteTeam()
                && isUnlockable(role.identifier());
    }

    /**
     * 这次施放是否需要玩家先输入一段文本。
     *
     * <p>只有模仿者里那两类「要文本」的技能（电报员 / 广播员）需要；
     * 走 {@link #EXTRA} 的自写适配器目前都不需要文本。
     */
    public static boolean needsText(ResourceLocation roleId) {
        Skill extra = EXTRA.get(roleId);
        if (extra != null) {
            return extra.needsText();
        }
        return ImitatorSkillRegistry.isMessageSkill(roleId);
    }

    /** 代表性冷却（tick）—— 给提示文案/物品 tooltip 用。 */
    public static int cooldownTicks(ResourceLocation roleId) {
        Skill extra = EXTRA.get(roleId);
        if (extra != null) {
            return extra.cooldownTicks();
        }
        return ImitatorSkillRegistry.getCooldown(roleId);
    }

    /**
     * 施放一次被解锁的技能 —— 自写适配器优先，其余交给官方模仿者。
     *
     * <p>不再换职业、不再代调第三方 handler（原因见类注释）。两条路径都有「谁都能放」的实现，
     * 所以持符者与持「继承之力」的玩家按 G 就能用，不依赖他自己是什么职业。
     *
     * @param text 文本类技能的内容；非文本技能传 {@code null}
     */
    public static Outcome cast(ServerPlayer player, ResourceLocation roleId, String text) {
        // 安全时间（开局）：官方用 SKILL_BANED 拦官方技能管线，但我们的施放不经过那条管线
        // （万法符直接调模仿者 execute / 自己写的适配器，继承之力也是自己调），所以在这里统一拦一次。
        // 放在最前面是为了让调用方的语义保持原样：FAIL ⇒ 不扣符纸、不写冷却。
        if (net.xiaoyu.addon.item.SafeTimeGuard.isBanned(player)) {
            net.xiaoyu.addon.XiaoyuAddon.LOGGER.info("[xiaoyu] 技能被安全时间拦下：player={} role={}",
                    player.getGameProfile().getName(), roleId);
            return new Outcome(Result.FAIL, 0);
        }
        Skill extra = EXTRA.get(roleId);
        if (extra != null) {
            return extra.cast().apply(player, text);
        }
        // isPermanent=false：临时技能语义，模仿者那边不会把这次施放写进永久槽位
        // （否则同一个玩家多次复制会把别人的技能槽占满）
        ImitatorPlayerComponent comp = ImitatorPlayerComponent.KEY.get(player);
        ImitatorSkillRegistry.SkillResult raw = ImitatorSkillRegistry.isMessageSkill(roleId)
                ? ImitatorSkillRegistry.executeMessage(roleId, player, text == null ? "" : text, comp, false)
                : ImitatorSkillRegistry.execute(roleId, player, null, comp, false);
        Result result = switch (raw) {
            case SUCCESS -> Result.SUCCESS;
            case HANDLED -> Result.HANDLED;
            case FAIL -> Result.FAIL;
        };
        return new Outcome(result, result == Result.SUCCESS ? ImitatorSkillRegistry.getCooldown(roleId) : 0);
    }

    /**
     * 职业显示名 —— 直接取职业对象的 {@code getName()}（本身是可翻译组件，客户端自己解析）。
     *
     * <p>为什么不用 {@code getName().getString()}：服务端没有客户端语言表，取字符串会变成原始键名。
     * 也不自己拼 key 字符串：校验器会把它当成「源码里出现的翻译键」去要求中英双语存在。
     */
    public static Component displayName(ResourceLocation roleId) {
        SRERole role = TMMRoles.getRole(roleId);
        return role != null ? role.getName() : Component.literal(roleId.getPath());
    }
}
