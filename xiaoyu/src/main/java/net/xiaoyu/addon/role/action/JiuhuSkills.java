package net.xiaoyu.addon.role.action;

import com.habitrain.core.api.role.v2.skill.RoleSkillSpec;
import io.wifi.starrailexpress.api.RoleSkill;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.xiaoyu.addon.XiaoyuAddon;

import java.util.List;

import net.xiaoyu.addon.role.catalog.JiuhuRoles;
import net.xiaoyu.addon.role.state.JiuhuRoleData;
/**
 * 酒狐的技能声明。
 *
 * <p>键位不用自己注册：官方 noellesroles 已经把 {@code key.noellesroles.ability} 绑成 **G**、
 * {@code key.noellesroles.next_ability} 绑成 **Y**，{@link RoleSkill} 会自动挂到这两个键上。
 * G = 放/收五子棋，Y 后续用来切「变声器」。
 */
public final class JiuhuSkills {

    /** 技能 id：xiaoyu:jiuhu_gomoku */
    public static final ResourceLocation GOMOKU_ID = XiaoyuAddon.id("jiuhu_gomoku");
    /** 技能 id：xiaoyu:jiuhu_voice */
    public static final ResourceLocation VOICE_ID = XiaoyuAddon.id("jiuhu_voice");

    private static RoleSkill.Definition gomoku;
    private static RoleSkill.Definition voice;

    private JiuhuSkills() {
    }

    public static List<RoleSkillSpec> specs() {
        if (gomoku == null) {
            gomoku = RoleSkill
                    .skill(GOMOKU_ID, "skill.xiaoyu.jiuhu.gomoku", ctx -> {
                        ServerPlayer player = ctx.player();
                        if (player == null || player.isSpectator()) {
                            return false;
                        }
                        return JiuhuGomoku.toggle(player);
                    })
                    // 冷却在 JiuhuGomoku 里按状态自己拦（放置/收回 10 秒、胜利后 3 分钟），
                    // 所以这里的静态冷却必须是 0，否则会叠成两套。
                    .cooldownSeconds(0)
                    .showOnHud(true)
                    .announceToSelf(true)
                    .build();
        }
        if (voice == null) {
            voice = RoleSkill
                    .skill(VOICE_ID, "skill.xiaoyu.jiuhu.voice", ctx -> {
                        ServerPlayer player = ctx.player();
                        if (player == null || player.isSpectator()) {
                            return false;
                        }
                        JiuhuRoleData data = JiuhuRoles.data(player);
                        // 变声器是赢棋奖励（小鱼 m03099），没拿到之前按 G 只提醒。
                        if (data == null || !data.isVoiceUnlocked()) {
                            player.displayClientMessage(
                                    net.minecraft.network.chat.Component
                                            .translatable("message.xiaoyu.jiuhu.voice_locked")
                                            .withStyle(net.minecraft.ChatFormatting.GRAY),
                                    true);
                            return false;
                        }
                        JiuhuVoice.cycle(player);
                        return true;
                    })
                    // 换档本身不消耗什么，只受「1 → 2 → 3 → 关」循环限制，不需要静态冷却。
                    .cooldownSeconds(0)
                    .showOnHud(true)
                    .announceToSelf(true)
                    .build();
        }
        // 顺序即 Y 键的轮换顺序：五子棋在前（默认显示的技能），变声器在后。
        return List.of(RoleSkillSpec.of(gomoku), RoleSkillSpec.of(voice));
    }
}
