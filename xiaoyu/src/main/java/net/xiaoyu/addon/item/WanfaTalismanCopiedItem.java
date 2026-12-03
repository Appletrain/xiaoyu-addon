package net.xiaoyu.addon.item;

import io.wifi.starrailexpress.api.SRERole;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.role.behavior.InheritedSkills;

import java.util.List;

/**
 * 万法符（已复制）—— 用空白符复制来的技能载体。
 *
 * <p>施放本身交给 {@link InheritedSkills}（内部再转官方模仿者的 {@code ImitatorSkillRegistry}）：
 * 非文本技能走 {@code execute}，电报/广播这两个要输入文本的走 {@code executeMessage}
 * （由 {@link WanfaChatCast} 接一条聊天消息当参数）。门禁表扩容后这里不用改。
 *
 * <p>次数与冷却（用户定案）：每张符放一次技能就消失；放技能的冷却取该技能原本的冷却
 * （{@link InheritedSkills#cooldownTicks}，模仿者表现有技能都是 90 秒）。
 *
 * <p>**只给技能，不给东西**（2026-10-31 第五轮定案）：复制这条路不返还对方商店的任何物品，
 * 也不会给刀。「原职业商店每样一个」只属于万业真血（被荒复活）那一条路，
 * 两条路共用门禁表（{@link InheritedSkills#isInheritable}），但产出物不同。
 *
 * <p>三个返回值的处理（模仿者原语义，见 {@code ImitatorPlayerComponent#applySkillCooldownAndConsume}）：
 * <ul>
 *   <li>{@code SUCCESS} —— 技能生效：扣掉这张符 + 进技能冷却；</li>
 *   <li>{@code HANDLED} —— 技能内部已处理（召回者的「标记地点」阶段）：**不消耗**、不进冷却，
 *       这样同一张符下一阶段还能用来传送；</li>
 *   <li>{@code FAIL} —— 条件不满足（没目标/没钱/被拒）：不消耗、不进冷却，只给提示。</li>
 * </ul>
 */
public class WanfaTalismanCopiedItem extends Item {

    public WanfaTalismanCopiedItem(Properties properties) {
        super(properties);
    }

    /**
     * 「这张符什么时候能再用」—— 记在服务端内存里，只用于提示与判定。
     *
     * <p>原版 {@code ItemCooldowns} 只能问「是否在冷却」，问不到剩余时长（1.21.1 没有暴露
     * 剩余 tick 的接口），而玩家反馈「说 90 秒，结果马上又能用」正是因为它既没判也没法显示。
     * 这里自己记一份到点时间：判定用它，提示的秒数也用它。
     */
    private static final java.util.Map<java.util.UUID, Long> READY_AT = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * 冷却中就不许施放（2026-11-02 用户报「显示 90 秒冷却，但实际没拦住」）。
     *
     * <p>提示只在**玩家真的按下右键时**刷一次，不做常驻读秒 ——
     * 用户 2026-11-02 明确要求「不要一直提示」。
     *
     * @param notify 是否给施放者发一条「还需 N 秒」的行动栏提示
     */
    private static boolean blockedByCooldown(ServerPlayer caster, boolean notify) {
        long now = caster.level().getGameTime();
        Long readyAt = READY_AT.get(caster.getUUID());
        if (readyAt == null || now >= readyAt) {
            if (readyAt != null) {
                READY_AT.remove(caster.getUUID());
            }
            return caster.getCooldowns().isOnCooldown(AddonItems.WANFA_TALISMAN_COPIED);
        }
        if (notify) {
            // 用 int 传参：1.21.1 的 TranslatableContents 在网络编码里对 Long 参数不保证替换，
            // 客户端会原样显示「还需 %s 秒」（用户 2026-11-02 报的第二个 %s）。
            int seconds = (int) Math.max(1L, (readyAt - now + 19L) / 20L);
            caster.displayClientMessage(Component.translatable(
                    "message.xiaoyu.gao_xiaodi.talisman_cooling", seconds)
                    .withStyle(ChatFormatting.RED), true);
        }
        return true;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (!(player instanceof ServerPlayer caster)) {
            return InteractionResultHolder.pass(player.getItemInHand(hand));
        }
        if (blockedByCooldown(caster, true)) {
            return InteractionResultHolder.pass(caster.getItemInHand(hand));
        }
        ItemStack stack = caster.getItemInHand(hand);
        ResourceLocation roleId = readRoleId(stack);
        if (roleId == null || !InheritedSkills.isUnlockable(roleId)) {
            caster.displayClientMessage(Component.translatable("message.xiaoyu.gao_xiaodi.talisman_failed")
                    .withStyle(ChatFormatting.RED), true);
            return InteractionResultHolder.pass(stack);
        }
        // 文本类技能（电报员 / 广播员）需要玩家输入内容：接一条聊天消息当参数，
        // 这条消息不会进公共聊天（见 WanfaChatCast）。
        if (InheritedSkills.needsText(roleId)) {
            WanfaChatCast.expect(caster, roleId, hand);
            return InteractionResultHolder.pass(stack);
        }
        cast(caster, roleId, hand, null);
        return InteractionResultHolder.pass(caster.getItemInHand(hand));
    }

    /**
     * 施放一张已复制的符（文本技能由 {@link WanfaChatCast} 带着文本调进来）。
     *
     * @param text 文本类技能的消息内容；非文本技能传 {@code null}
     */
    public static void cast(ServerPlayer caster, ResourceLocation roleId, InteractionHand hand, String text) {
        // 文本类技能是「先接一条聊天、再由聊天回调调进来」，那条路径绕过了 use() 的入口，
        // 所以冷却必须在这里再判一次，否则打完电报还能立刻再放一张。
        if (blockedByCooldown(caster, true)) {
            return;
        }
        InheritedSkills.Outcome outcome = InheritedSkills.cast(caster, roleId, text);
        XiaoyuAddon.LOGGER.info("[xiaoyu] 万法符施放：{} 技能={} 结果={}", caster.getName().getString(), roleId,
                outcome.result());

        ItemStack stack = caster.getItemInHand(hand);
        switch (outcome.result()) {
            case SUCCESS -> {
                // 开关型技能（咸鱼晒太阳）：这张符**不消耗、不进冷却** ——
                // 否则「躺下」那一下就把符用掉了，起身时手里没东西可右键。
                // 官方管线对 toggleable 也是「冷却中仍可施放（用于关闭）」，这里对齐同一语义。
                if (outcome.toggle()) {
                    caster.displayClientMessage(Component.translatable(
                            "message.xiaoyu.gao_xiaodi.talisman_toggled",
                            InheritedSkills.displayName(roleId)).withStyle(ChatFormatting.GRAY), true);
                    return;
                }
                // 冷却取「这次实际施放的那个技能」的值：多技能职业每次随机一个
                int cooldown = outcome.cooldownTicks() > 0
                        ? outcome.cooldownTicks()
                        : InheritedSkills.cooldownTicks(roleId);
                caster.getCooldowns().addCooldown(AddonItems.WANFA_TALISMAN_COPIED, cooldown);
                READY_AT.put(caster.getUUID(), caster.level().getGameTime() + cooldown);
                stack.shrink(1);
                caster.displayClientMessage(Component.translatable("message.xiaoyu.gao_xiaodi.talisman_used",
                        cooldown / 20).withStyle(ChatFormatting.GRAY), true);
            }
            case HANDLED -> caster.displayClientMessage(
                    Component.translatable("message.xiaoyu.gao_xiaodi.talisman_handled")
                            .withStyle(ChatFormatting.GRAY), true);
            case FAIL -> caster.displayClientMessage(
                    Component.translatable("message.xiaoyu.gao_xiaodi.talisman_failed")
                            .withStyle(ChatFormatting.RED), true);
        }
    }

    /** 对局结束清理：这张表的 key 是玩家 UUID，跨局留着会把上一局的冷却带到下一局。 */
    public static void clearCooldowns() {
        READY_AT.clear();
    }

    private static ResourceLocation readRoleId(ItemStack stack) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return ResourceLocation.tryParse(tag.getString(WanfaTalismanItem.TAG_ROLE));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip,
                                TooltipFlag flag) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        String who = tag.getString(WanfaTalismanItem.TAG_PLAYER_NAME);
        // 职业名必须在这里**按 id 重新取组件**（2026-11-02 用户报「符下面显示的是英文」）：
        // NBT 里的 TAG_ROLE_NAME 是服务端用 getString() 写进去的死字符串（服务端没有客户端语言表，
        // 拿到的是 en_us 或原始键名）。TAG_ROLE 存的是职业 id，客户端按 id 查得到
        // translatable("announcement.star.role.<path>")，于是跟随玩家语言。
        ResourceLocation roleId = readRoleId(stack);
        Component roleName = roleId != null
                ? InheritedSkills.displayName(roleId)
                : Component.literal(tag.getString(WanfaTalismanItem.TAG_ROLE_NAME));
        if (!who.isEmpty() || !roleName.getString().isEmpty()) {
            tooltip.add(Component.translatable("tooltip.xiaoyu.wanfa_talisman_copied", who, roleName)
                    .withStyle(ChatFormatting.LIGHT_PURPLE));
        }
        if (roleId != null) {
            tooltip.add(Component.translatable("tooltip.xiaoyu.wanfa_talisman_cast",
                    InheritedSkills.cooldownTicks(roleId) / 20).withStyle(ChatFormatting.GRAY));
        }
    }

    /** 判断这个职业是否可复制（给外部提示用）—— 与复制时的门槛是同一张表。 */
    public static boolean isCopyable(SRERole role) {
        return InheritedSkills.isInheritable(role);
    }
}
