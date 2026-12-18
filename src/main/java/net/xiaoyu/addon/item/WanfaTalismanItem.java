package net.xiaoyu.addon.item;

import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.role.state.GaoxiaodiRoleData;
import net.xiaoyu.addon.role.behavior.InheritedSkills;

import java.util.List;

import net.xiaoyu.addon.role.behavior.AddonRoundCleanup;
import net.xiaoyu.addon.role.catalog.GaoxiaodiRoles;
/**
 * 万法符（空白符）——高小弟的商店道具，机制直接复用官方「模仿者」。
 *
 * <p>右键一个**活着的**好人阵营玩家（平民 / 模组好人，**警长不算**），且其职业在
 * {@link InheritedSkills} 门禁表里，就有 {@link #COPY_SUCCESS_CHANCE} 的概率复制成功：
 * 符纸变成「已复制的万法符」（{@link WanfaTalismanCopiedItem}），NBT 里记下
 * {@code role / player} 与两份显示名。失败的三种情况都不消耗符纸
 * （阵营/职业不合格、已被复制过、冷却中、运气没中），但**运气没中照样吃一次复制冷却**，
 * 否则可以无限右键刷到成功为止。
 *
 * <p><b>为什么复用模仿者而不是自己按 v2 技能表复制</b>（2026-10-31 用户定案
 * 「只是仿照代码，然后他能偷的也都能偷」）：模仿者的 18 个技能几乎都不是 v2
 * {@code RoleSkill}，而是各自独立的组件/事件实现，通用反射根本取不到；只有把施放
 * 转给 {@code ImitatorSkillRegistry#execute} / {@code executeMessage} 才能做到「他能偷的都能偷」。
 * 门禁本身收在 {@link InheritedSkills} 里，后续扩招只改那一张表。
 *
 * <p>复制冷却 30 秒、成功率 60%（2026-10-31 用户定案）；每张符放一次技能就消失，
 * 放技能的冷却取被复制技能原本的冷却（见 {@link WanfaTalismanCopiedItem}）。
 */
public class WanfaTalismanItem extends Item {

    /** 复制冷却（秒）—— 用户定案：对平民/好人复制的 cd。 */
    public static final int COPY_COOLDOWN_SECONDS = 30;

    /** 复制成功率 —— 用户定案（2026-10-31 三轮）：60%，失败不消耗符纸但照样进复制冷却。 */
    public static final float COPY_SUCCESS_CHANCE = 0.6F;


    /** 最多同时持有 3 张（第 4 张开始才堆叠，即上限就是 3）。 */
    public static final int MAX_STACK = 3;

    /**
     * 整个背包最多同时存在 3 张（用户定案 2026-11-01）。
     *
     * <p>和 {@link #MAX_STACK} 的区别：那个只是**单格**上限（3 张堆一格），
     * 商店连买两次就会变成两格 3 张。所以真正要拦的是「全背包总数」，
     * 拦点在 {@code GaoxiaodiRoles} 的商店条目里（{@code canBuy}）。
     */
    public static final int MAX_INVENTORY = 3;

    public static final String TAG_SKILL = "WanfaSkill";
    public static final String TAG_ROLE = "WanfaRole";
    public static final String TAG_PLAYER = "WanfaPlayer";
    public static final String TAG_PLAYER_NAME = "WanfaPlayerName";
    public static final String TAG_ROLE_NAME = "WanfaRoleName";
    public static final String TAG_TOKEN = "WanfaToken";

    public WanfaTalismanItem(Properties properties) {
        super(properties);
    }

    /**
     * 复制冷却的「到点时刻」。
     *
     * <p>为什么不用 `ItemCooldowns` 直接问：1.21.1 只暴露 `isOnCooldown`，问不到剩余 tick，
     * 而玩家要看的是「还剩几秒」。这里和 {@code WanfaTalismanCopiedItem.READY_AT} 同一套做法：
     * 施放/复制时记到点时间，读秒时自己算。表在回合结束时由 `AddonRoundCleanup` 一并清。
     */
    private static final java.util.Map<java.util.UUID, Long> COPY_READY_AT =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static int copyRemainingSeconds(ServerPlayer caster) {
        long now = caster.level().getGameTime();
        Long readyAt = COPY_READY_AT.get(caster.getUUID());
        if (readyAt == null || now >= readyAt) {
            return 0;
        }
        return (int) Math.max(1L, (readyAt - now + 19L) / 20L);
    }

    /** 对局结束清理：UUID 表跨局留着会让下一局一开局就报「还需 N 秒」。 */
    public static void clearCopyCooldowns() {
        COPY_READY_AT.clear();
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target,
                                                  InteractionHand hand) {
        if (!(player instanceof ServerPlayer caster) || !(target instanceof ServerPlayer victim)) {
            return InteractionResult.SUCCESS;
        }
        if (!(caster.level() instanceof ServerLevel level)) {
            return InteractionResult.SUCCESS;
        }
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(level);
        if (gameWorld == null || !gameWorld.isRunning() || SafeTimeGuard.isBanned(caster)) {
            return InteractionResult.SUCCESS;
        }

        // 只能对活人用：官方判死是 setGameMode(SPECTATOR)，isPlayerAliveAndSurvival 已把旁观算死
        if (!PlayerParticipation.isActive(victim)) {
            caster.displayClientMessage(Component.translatable("message.xiaoyu.gao_xiaodi.talisman_invalid")
                    .withStyle(ChatFormatting.RED), true);
            return InteractionResult.SUCCESS;
        }
        SRERole role = gameWorld.getRole(victim);
        // 目标门槛统一收在 InheritedSkills（好人阵营 + 非警长 + 有技能实现）。
        // 警长被排除是用户定案（2026-10-31 三轮），理由同万业真血：警长有按钮技能，
        // 复制过去会与警长机制打架。
        if (!InheritedSkills.isInheritable(role)) {
            caster.displayClientMessage(Component.translatable("message.xiaoyu.gao_xiaodi.talisman_invalid")
                    .withStyle(ChatFormatting.RED), true);
            return InteractionResult.SUCCESS;
        }
        // 每个玩家只能被同一个人复制一次（用户定案：不能重复复制同一个玩家）
        GaoxiaodiRoleData data = GaoxiaodiRoleData.get(caster);
        if (data != null && data.hasCopied(victim.getUUID())) {
            // 以前这里错用了 talisman_used（那条带一个「冷却秒数」参数），
            // 于是聊天栏会原样显示「万法符已用掉，%s 秒后冷却结束」——用户 2026-11-02 报的就是这个。
            caster.displayClientMessage(Component.translatable(
                            "message.xiaoyu.gao_xiaodi.talisman_already_copied")
                    .withStyle(ChatFormatting.GRAY), true);
            return InteractionResult.SUCCESS;
        }
        if (caster.getCooldowns().isOnCooldown(this)) {
            // 复制冷却中：按用户 2026-11-02 的口径，右键**当场**告诉他还剩几秒（不是一直刷屏）。
            // 原版 ItemCooldowns 问不到剩余 tick，所以自己记到点时间（见 COPY_READY_AT）。
            int seconds = copyRemainingSeconds(caster);
            caster.displayClientMessage(Component.translatable(
                            "message.xiaoyu.gao_xiaodi.talisman_copy_cooling", seconds)
                    .withStyle(ChatFormatting.RED), true);
            return InteractionResult.SUCCESS;
        }
        // 60% 成功率（用户定案 2026-10-31 三轮）。失败**不消耗**符纸，但照样吃一次
        // 复制冷却 —— 否则零成本右键就能刷到成功，60% 形同虚设。
        if (caster.getRandom().nextFloat() >= COPY_SUCCESS_CHANCE) {
            caster.getCooldowns().addCooldown(this, COPY_COOLDOWN_SECONDS * 20);
            COPY_READY_AT.put(caster.getUUID(),
                    caster.level().getGameTime() + COPY_COOLDOWN_SECONDS * 20L);
            caster.displayClientMessage(Component.translatable(
                            "message.xiaoyu.gao_xiaodi.talisman_copy_rolled_fail",
                            Math.round(COPY_SUCCESS_CHANCE * 100), COPY_COOLDOWN_SECONDS)
                    .withStyle(ChatFormatting.RED), true);
            XiaoyuAddon.LOGGER.info("[xiaoyu] 万法符复制失败（摇号）：{} -> {}",
                    caster.getGameProfile().getName(), victim.getGameProfile().getName());
            return InteractionResult.SUCCESS;
        }

        // ① 生成一张已复制的符（不堆叠：copied 物品 stacksTo(1)）
        //
        // 复制这条路**只产出一张已写符**：不给商店物品、不给刀、不动对方背包
        // （2026-10-31 第五轮定案）。「原职业商店每样一个」是万业真血的产出物，两者不要混。
        // 技能是谁的、能不能放，全由 InheritedSkills 的门禁表决定。
        ItemStack copied = new ItemStack(AddonItems.WANFA_TALISMAN_COPIED);
        CompoundTag tag = new CompoundTag();
        tag.putString(TAG_ROLE, role.identifier().toString());
        tag.putString(TAG_PLAYER, victim.getUUID().toString());
        tag.putString(TAG_PLAYER_NAME, victim.getGameProfile().getName());
        tag.putString(TAG_ROLE_NAME, role.getName().getString());
        tag.putString(TAG_TOKEN, java.util.UUID.randomUUID().toString());
        copied.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));

        // ② 扣掉一张空白符，并把已写符放到**同一格**
        //
        // 2026-10-31 修：原来是 stack.shrink(1) + getInventory().add(copied)。
        // 手上只有 1 张时 shrink 把格子清空，add() 又去找「第一个空位」，
        // 玩家视角就是「符凭空消失了」（加了日志才看清扔到了别的格子/掉落）。
        // 现在少于 2 张直接在原格替换，多张才走 add（丢不掉就掉地上）。
        boolean handReplaced = false;
        if (stack.getCount() <= 1) {
            if (hand == InteractionHand.MAIN_HAND) {
                caster.getInventory().setItem(caster.getInventory().selected, copied);
            } else {
                caster.setItemInHand(InteractionHand.OFF_HAND, copied);
            }
            handReplaced = true;
        } else {
            stack.shrink(1);
            if (!caster.getInventory().add(copied)) {
                caster.drop(copied, false);
            }
        }
        XiaoyuAddon.LOGGER.info("[xiaoyu] 万法符复制：{} 复制了 {}（{}） 同格替换={} 剩余空白={}",
                caster.getName().getString(), victim.getGameProfile().getName(),
                tag.getString(TAG_ROLE_NAME), handReplaced,
                caster.getInventory().countItem(AddonItems.WANFA_TALISMAN));
        // ③ 记录「已复制过此人」+ 复制冷却
        if (data != null) {
            data.markCopied(victim.getUUID());
        }
        caster.getCooldowns().addCooldown(this, COPY_COOLDOWN_SECONDS * 20);
        COPY_READY_AT.put(caster.getUUID(),
                caster.level().getGameTime() + COPY_COOLDOWN_SECONDS * 20L);
        // 职业名用**组件**而不是 NBT 里那份服务端解析过的字符串（2026-11-02 用户报「显示英文」）：
        // role.getName() 是 translatable("announcement.star.role.<path>")，客户端自己按语言解析。
        caster.displayClientMessage(Component.translatable("message.xiaoyu.gao_xiaodi.talisman_copied",
                victim.getGameProfile().getName(), role.getName()).withStyle(ChatFormatting.GREEN), false);
        return InteractionResult.SUCCESS;
    }
}
