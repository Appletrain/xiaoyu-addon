package net.xiaoyu.addon.role.action;

import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import io.wifi.starrailexpress.api.RoleSkill;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.xiaoyu.addon.XiaoyuAddon;

import net.xiaoyu.addon.role.catalog.YaqiRoles;
import net.xiaoyu.addon.role.state.YaqiRoleData;
/**
 * 妖姬的技能定义。
 *
 * <h2>只有【黑雾】是「按键技能」</h2>
 * 能力②【黑雾】按技能键触发（默认 G 键，由 SRE 统一技能系统管），冷却
 * {@link YaqiRoleData#MIST_COOLDOWN_TICKS}（100 秒）。
 *
 * <p>⚠️ 能力①【变形】**不在这里** —— 它是「打开背包点击玩家头像」触发的，
 * 走 {@link net.xiaoyu.addon.network.YaqiTransformC2SPacket}，冷却由
 * {@link YaqiRoleData} 自己维护。原因：{@code RoleSkill} 的冷却模型是
 * 「键按下 → handler 返回 true → 进冷却」，而变形的触发点不在按键上。
 *
 * <p>⚠️ 冷却走 SRE 统一技能系统的 {@code cooldownSeconds(...)}（= 100 秒），
 * **不要自己再另存一份**：技能 HUD 的「就绪 / 冷却剩 N 秒」读的是
 * {@code SREAbilityPlayerComponent} 里由 {@code ability.markSkillUsed(definition)}
 * 写入的冷却，而它取的正是 {@code definition.cooldownTicks()}。
 *
 * <p>2026-10-16 修：原先这里写 {@code cooldownSeconds(1)}、把 100 秒冷却放在
 * {@link YaqiRoleData} 里自己递减 —— 结果技能 1 秒就绪、右下角一直显示"就绪"，
 * 但实际按不动（被我自己那份计时挡住）。两套计时打架，删掉自制那份。
 */
public final class YaqiSkills {

    /** 【黑雾】技能 id */
    public static final ResourceLocation MIST_ID = XiaoyuAddon.id("yaqi_mist");

    /** 【黑雾】冷却（秒）—— 需求原文 100 秒。交给技能系统，不再另存。 */
    public static final int MIST_COOLDOWN_SECONDS = YaqiRoleData.MIST_COOLDOWN_TICKS / 20;

    private YaqiSkills() {
    }

    /**
     * 构建【黑雾】技能定义。
     *
     * <p>handler 返回 {@code true} 表示"技能生效"，技能系统随即按定义里的冷却开始计时。
     * 冷却期间 SRE 会在调用 handler **之前**就拦下按键并提示，所以这里不必自查冷却。
     */
    public static RoleSkill.Definition buildMist() {
        return RoleSkill.skill(MIST_ID, "skill.xiaoyu.yaoji.mist", ctx -> {
            ServerPlayer player = ctx.player();
            if (player == null
                    || !PlayerParticipation.isActive(player)
                    || com.habitrain.core.api.MatchRestStateApi.isResting(player)) {
                return false;
            }
            ServerLevel level = player.serverLevel();
            if (level == null) {
                return false;
            }

            YaqiRoleData data = YaqiRoles.data(player);
            if (data == null) {
                return false;
            }

            data.startMist();
            data.sync();
            YaqiClientEffects.applyMistEffects(player);

            player.displayClientMessage(
                    Component.translatable("message.xiaoyu.yaoji.mist_start"), false);
            XiaoyuAddon.LOGGER.info("[妖姬·黑雾] 释放: player={} 持续={}tick 冷却={}s",
                    player.getName().getString(),
                    YaqiRoleData.MIST_DURATION_TICKS,
                    MIST_COOLDOWN_SECONDS);
            return true;
        })
                // ★ 真正的冷却（100 秒）：技能 HUD 的倒计时与"就绪"判定都读它
                .cooldownSeconds(MIST_COOLDOWN_SECONDS)
                .showOnHud(true)
                .announceToSelf(true)
                .build();
    }
}
