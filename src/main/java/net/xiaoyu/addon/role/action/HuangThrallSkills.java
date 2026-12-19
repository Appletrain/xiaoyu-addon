package net.xiaoyu.addon.role.action;

import com.habitrain.core.api.role.v3.skill.RoleSkillSpec;
import io.wifi.starrailexpress.api.RoleSkill;
import io.wifi.starrailexpress.api.data.RoleData;
import io.wifi.starrailexpress.cca.SREAbilityPlayerComponent;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.item.WanfaChatCast;
import org.jetbrains.annotations.Nullable;

import java.util.List;

import net.xiaoyu.addon.role.behavior.InheritedSkills;
import net.xiaoyu.addon.role.state.HuangThrallRoleData;
/**
 * 倒戈者的「继承之力」—— 万业真血把他拉起来时，如果原职业有可解锁技能，按 G 施放。
 *
 * <p>施放链路与万法符完全一致（都走 {@link InheritedSkills}），区别只在门禁来源：
 * 万法符是「复制过这个职业」，倒戈者是「万业真血继承过这个职业」。
 *
 * <p>冷却为什么不交给 {@code RoleSkill} 的 definition 固定值：每个被继承职业的冷却不同
 * （{@code InheritedSkills.cooldownTicks}），而 HUD 读的是同一份 ability CCA，
 * 所以成功时手动 {@code setSkillCooldown}，handler 返回 false 阻止管线再叠一层固定冷却。
 */
public final class HuangThrallSkills {

    /** 技能 id：xiaoyu:thrall_inherit */
    public static final ResourceLocation INHERIT_ID = XiaoyuAddon.id("thrall_inherit");

    private HuangThrallSkills() {
    }

    public static RoleSkill.Definition inheritDefinition() {
        return RoleSkill.skill(INHERIT_ID, "skill.xiaoyu.huang_thrall.inherit",
                        HuangThrallSkills::onUse)
                // 兜底值：实际冷却在成功分支按继承来的职业写回（见 castNow）
                .cooldownSeconds(90)
                .showOnHud(true)
                .announceToSelf(false)
                .build();
    }

    public static List<RoleSkillSpec> skillSpecs() {
        return List.of(RoleSkillSpec.of(inheritDefinition()));
    }

    private static boolean onUse(RoleSkill.RoleSkillContext ctx) {
        ServerPlayer player = ctx.player();
        ResourceLocation roleId = grantedRole(player);
        if (roleId == null) {
            player.displayClientMessage(Component.translatable("message.xiaoyu.huang.thrall_no_inherit")
                    .withStyle(ChatFormatting.GRAY), true);
            return false;
        }
        if (InheritedSkills.needsText(roleId)) {
            // 电报员/广播员要一段文本：走万法符那条聊天通道（消息不广播，30 秒超时）
            WanfaChatCast.expect(player,
                    sender -> roleId.equals(grantedRole(sender))
                            && SREAbilityPlayerComponent.KEY.get(sender).canUseSkill(INHERIT_ID)
                            && !net.xiaoyu.addon.item.SafeTimeGuard.isBanned(sender),
                    (sender, text) -> castNow(sender, roleId, text),
                    "message.xiaoyu.huang.thrall_need_text");
            return false;
        }
        return castNow(player, roleId, null);
    }

    @Nullable
    private static ResourceLocation grantedRole(ServerPlayer player) {
        HuangThrallRoleData data = RoleData.getNullable(HuangThrallRoleData.class, player);
        return data == null ? null : data.getGrantedRole();
    }

    private static boolean castNow(ServerPlayer player, ResourceLocation roleId, String text) {
        InheritedSkills.Outcome outcome = InheritedSkills.cast(player, roleId, text);
        XiaoyuAddon.LOGGER.info("[xiaoyu] 倒戈者施放继承技能：{} 职业={} 结果={}",
                player.getName().getString(), roleId, outcome.result());
        switch (outcome.result()) {
            case SUCCESS -> {
                if (outcome.toggle()) {
                    // 开关型技能（咸鱼晒太阳这类）：这一下可能是「开」也可能是「收招」，
                    // 两种都得能立刻再按 —— 所以不写冷却，只提示状态。
                    // 写冷却的后果就是「躺下了，起身键被自己的冷却挡住」。
                    player.displayClientMessage(Component.translatable("message.xiaoyu.huang.thrall_cast_toggle",
                            InheritedSkills.displayName(roleId)).withStyle(ChatFormatting.AQUA), true);
                    return false;
                }
                // 与万法符同一套冷却来源：这次实际抽中的技能自己的冷却
                // （多技能职业每次随机一个，冷却跟着抽中的那个走）
                int cooldown = outcome.cooldownTicks() > 0
                        ? outcome.cooldownTicks()
                        : InheritedSkills.cooldownTicks(roleId);
                SREAbilityPlayerComponent ability = SREAbilityPlayerComponent.KEY.get(player);
                if (ability != null) {
                    ability.setSkillCooldown(INHERIT_ID, cooldown);
                    ability.sync();
                }
                player.displayClientMessage(Component.translatable("message.xiaoyu.huang.thrall_cast",
                                InheritedSkills.displayName(roleId), cooldown / 20)
                        .withStyle(ChatFormatting.AQUA), true);
            }
            case HANDLED -> player.displayClientMessage(
                    Component.translatable("message.xiaoyu.huang.thrall_handled")
                            .withStyle(ChatFormatting.GRAY), true);
            case FAIL -> player.displayClientMessage(
                    Component.translatable("message.xiaoyu.huang.thrall_cast_fail")
                            .withStyle(ChatFormatting.RED), true);
        }
        // 一律返回 false：冷却由上面显式写入（含成功分支），不让管线再叠一次
        return false;
    }
}
