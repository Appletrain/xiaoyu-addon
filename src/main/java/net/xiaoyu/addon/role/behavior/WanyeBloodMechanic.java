package net.xiaoyu.addon.role.behavior;

import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import io.wifi.starrailexpress.contract.economy.EconomyEvents.LedgerCategory;

import com.habitrain.core.api.role.v2.skill.RoleSkillSpec;
import io.wifi.starrailexpress.api.RoleSkill;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.api.role.RoleRuntime;
import io.wifi.starrailexpress.api.data.RoleData;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.cca.SREPlayerShopComponent;
import io.wifi.starrailexpress.content.entity.PlayerBodyEntity;
import io.wifi.starrailexpress.event.OnDeathWithBody;
import io.wifi.starrailexpress.event.OnPlayerDeath;
import io.wifi.starrailexpress.game.GameUtils;
import io.wifi.starrailexpress.game.ShopContent;
import com.habitrain.core.api.MatchRestStateApi;
import io.wifi.starrailexpress.index.TMMItems;
import io.wifi.starrailexpress.util.ShopEntry;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.xiaoyu.addon.XiaoyuAddon;
import org.agmas.noellesroles.packet.BroadcastMessageS2CPacket;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.xiaoyu.addon.role.catalog.HuangRoles;
import net.xiaoyu.addon.role.state.HuangRoleData;
/**
 * 万业真血（荒的技能，一局最多拉起 2 人）。
 *
 * <p>用户定案（2026-10-31 第二轮）：**右键对着尸体**使用，把尸体对应的**平民**拉起来。
 *
 * <h2>拉起来之后：保留职业 + 阵营改成杀手侧（2026-11-01 方案 B）</h2>
 * 旧实现是 {@code changeRole} 成 {@code xiaoyu:huang_thrall}（杀手中立），一次拿到「同胜负 / 界面
 * 显示杀手中立 / 免小脑」，但**技能表跟着角色对象一起被换掉** —— 被拉起来的人立刻失去自己的主动技能，
 * 用户实测后要求改掉。现在改为：
 * <ul>
 * <li>职业不动（技能、商店、组件全部原生可用）；</li>
 * <li>把 UUID 记进 {@link Traitors}；</li>
 * <li>由 {@code mixin\TraitorFactionMixin} 改写胜负人头与 {@code isKillerTeam}，
 *     {@code mixin\TraitorXiaoNaoMixin} 豁免小脑。</li>
 * </ul>
 * 结算按中立展示，局内仍沿用原职业。
 *
 * <p>目标限定**平民阵营**（警长不算，沿用「复制/继承只对平民」的口径）；拉起后刀是保底人人有，
 * 商店里每样再各给一个（没商店就只给刀）。
 *
 * <p>复活本身走官方 {@link GameUtils#revivePlayer}（清死亡惩罚/除颤器状态、恢复重力、传送、
 * 切回冒险模式、重置语音、写入回放记录），与医生除颤器同一条链路。
 */
public final class WanyeBloodMechanic {

    /** 本局最多拉起几人（用户定案：最多 2 名）。 */
    public static final int MAX_BLOOD_TARGETS = 2;

    /**
     * 每次施放的金币消耗（2026-11-02 用户定案 200，2026-11-03 改为 100）。
     *
     * <p>口径：先验后扣 —— 余额不足直接拒绝并提示，不进复活流程；预扣后按复活结果结算，
     * 这样「点了但目标不对/次数用完」不会白花钱。
     */
    public static final int BLOOD_COST = 100;

    /** 右键尸体允许的距离平方（5 格）—— 尸体碰撞箱很小，留点余量。 */
    public static final double USE_RANGE_SQR = 25.0D;

    private WanyeBloodMechanic() {
    }

    /** 技能定义（由 {@link HuangRoles#skillSpecs()} 声明，HUD 上给操作提示）。 */
    public static final net.minecraft.resources.ResourceLocation SKILL_ID =
            XiaoyuAddon.id("wanye_true_blood");

    /**
     * 技能定义。
     *
     * <p>用户定案（2026-11-01）：万业真血**只有右键尸体**这一个入口 —— G 键不该有任何反应。
     * 所以这里 {@code showOnHud(false)} 让官方技能条不画它，handler 直接返回 false 且不提示
     * （返回 false 顺带保证不会让官方管线写冷却）。
     */
    public static RoleSkill.Definition build() {
        return RoleSkill.skill(SKILL_ID, "skill.xiaoyu.huang.wanye_true_blood",
                        (ctx) -> false)
                .cooldownSeconds(1)          // 真正的「一局两次」由 HuangRoleData 拦
                .showOnHud(false)
                .build();
    }

    public static List<RoleSkillSpec> skillSpecs() {
        return List.of(RoleSkillSpec.of(build()));
    }

    /**
     * 本局「真的阵亡过」的玩家（2026-11-02 用户要求：「必须对着尸体右键，复活的是对应这具尸体的人」）。
     *
     * <p>光判 {@code dead.isSpectator()} 不够 —— 中途观战加入、被太渊附身（{@code POSSESSING}
     * 也是 SPECTATOR）、上一局遗留尸体，都会被当成「可复活」。这里只认官方 {@code OnPlayerDeath}
     * 真实派发过的死亡（官方判死路径 {@code GameUtils.killPlayer} 才会触发），回合结束清空。
     */
    private static final java.util.Map<UUID, UUID> PENDING_BODY = new ConcurrentHashMap<>();
    private static final java.util.Map<UUID, UUID> CONFIRMED_BODY = new ConcurrentHashMap<>();

    /**
     * 正在被拉起的玩家（防重入）。
     *
     * <p>2026-12-06 用户报「钱扣了两次、还复活了两次、场上出现两个同一个人」：同一 tick 里
     * 客户端可能连发多次右键、或者同一名死者身上不止一具尸体，两次调用都通过了
     * {@code hasBloodTarget} 检查（它在流程最末尾才写入），于是各自复活一次、各扣一次钱。
     * 这里用「按死者 UUID」的短锁把整段流程串行化，第一次没跑完之前第二次直接拒绝。
     */
    private static final Set<UUID> ACTIVE_CASTERS = ConcurrentHashMap.newKeySet();
    private static final Set<UUID> REVIVING = ConcurrentHashMap.newKeySet();

    /**
     * 右键节流用：尸体 UUID → 上次处理的游戏时间。
     *
     * <p>客户端右键会连发，同一 tick 能进 10 次以上；没有节流时每次都白跑一遍校验，
     * 日志也会被刷屏（2026-11-02 日志里 15:16:52 同一具尸体连打 11 行）。
     */
    private static final java.util.Map<UUID, Long> LAST_TOUCH = new ConcurrentHashMap<>();

    /** 注册右键尸体监听（在 AddonEvents 里调用一次）。 */
    public static void register() {
        UseEntityCallback.EVENT.register((player, world, hand, entity, hitResult) ->
                onUseEntity(player, entity));
        // 只记录「官方判死」过的玩家：复活时必须命中这张表，见 tryBlood
        // SRE 先生成尸体再判死，两次事件配对后才给当前尸体复活资格。
        OnDeathWithBody.EVENT.register((victim, killer, reason, body) -> {
            if (victim instanceof ServerPlayer && body != null) {
                PENDING_BODY.put(victim.getUUID(), body.getUUID());
            }
        });
        OnPlayerDeath.EVENT.register((player, reason) -> {
            if (!(player instanceof ServerPlayer)) return;
            UUID id = player.getUUID();
            UUID body = PENDING_BODY.remove(id);
            if (body == null) CONFIRMED_BODY.remove(id);
            else CONFIRMED_BODY.put(id, body);
        });
    }

    public static void clearDeaths() {
        ACTIVE_CASTERS.clear();
        REVIVING.clear();
        PENDING_BODY.clear();
        CONFIRMED_BODY.clear();
        LAST_TOUCH.clear();
    }

    private static net.minecraft.world.InteractionResult onUseEntity(
            net.minecraft.world.entity.player.Player player, Entity entity) {
        if (!(entity instanceof PlayerBodyEntity body)
                || !(player instanceof ServerPlayer caster)
                || caster.level().isClientSide()) {
            return net.minecraft.world.InteractionResult.PASS;
        }
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(caster.level());
        // 只认荒本人
        if (!gameWorld.isRole(caster, HuangRoles.HUANG)) {
            return net.minecraft.world.InteractionResult.PASS;
        }
        // 假尸体（晒太阳 / 末日罪人 / 殡仪师做的）不是「某个人的尸体」，不能拉
        if (body.getComponent() != null && body.getComponent().isFakeBody) {
            XiaoyuAddon.LOGGER.info("[xiaoyu] 万业真血拒绝：假尸体 body={}", body.getUUID());
            return net.minecraft.world.InteractionResult.PASS;
        }
        // 同一具尸体 1 秒内只处理一次：2026-11-02 的服端日志里出现过同一 tick 内 11 次重复触发
        // （客户端右键连发），每次都白跑一遍完整校验。按「尸体 UUID + 游戏时间」节流。
        // 同一 tick 内的重复触发（客户端右键连发）只处理一次。
        // 2026-12-06 修：原来按 20 tick（1 秒）节流，会把「第一次因为距离不足/次数已满而失败后，
        // 玩家调整姿势再按」的合法重试一并吞掉 —— 玩家看到的就是「按一次没反应，再按一次才成功」。
        // 幂等性改由 tryBlood 里的 REVIVING 锁 + hasBloodTarget 保证，这里只去重同 tick 的连发。
        long now = caster.level().getGameTime();
        Long last = LAST_TOUCH.get(body.getUUID());
        if (last != null && last == now) {
            return net.minecraft.world.InteractionResult.PASS;
        }
        LAST_TOUCH.put(body.getUUID(), now);
        if (LAST_TOUCH.size() > 512) {
            LAST_TOUCH.clear();
        }
        // 诊断用：确认右键确实打到了尸体、以及尸体记的是谁的 UUID（排查用，稳定后可删）
        XiaoyuAddon.LOGGER.info("[xiaoyu] 万业真血：荒右键尸体 body={} 主人={}",
                body.getUUID(), body.getPlayerUuid());
        return tryBlood(caster, body)
                ? net.minecraft.world.InteractionResult.SUCCESS
                : net.minecraft.world.InteractionResult.PASS;
    }

    public static boolean tryBlood(ServerPlayer caster, PlayerBodyEntity body) {
        // 施放者必须是活人（2026-11-02 用户报：「荒阵亡后变成旁观，右键尸体还能复活」）：
        // 职业不会因为阵亡就被摘掉（`isRole(caster, HUANG)` 对旁观者同样为真），
        // 所以入口那层「是不是荒」拦不住死人。官方判活的工具函数把 SPECTATOR 当死，正合这里。
        var match = SREGameWorldComponent.KEY.get(caster.level());
        if (!match.isRunning() || !match.isRole(caster, HuangRoles.HUANG)
                || body.level() != caster.level() || body.isRemoved() || body.getPlayerUuid() == null
                || (body.getComponent() != null && body.getComponent().isFakeBody)) {
            return false;
        }
        if (!PlayerParticipation.isActive(caster) || MatchRestStateApi.isResting(caster)) {
            XiaoyuAddon.LOGGER.info("[xiaoyu] 万业真血拒绝：施放者已阵亡 caster={} 状态={}",
                    caster.getGameProfile().getName(), caster.gameMode.getGameModeForPlayer());
            return false;
        }
        HuangRoleData data = RoleData.getNullable(HuangRoleData.class, caster);
        if (data == null) {
            return false;
        }
        if (data.getBloodUsed() >= MAX_BLOOD_TARGETS) {
            caster.displayClientMessage(Component.translatable("message.xiaoyu.huang.blood_exhausted")
                    .withStyle(ChatFormatting.RED), true);
            return false;
        }
        if (caster.distanceToSqr(body) > USE_RANGE_SQR) {
            caster.displayClientMessage(Component.translatable("message.xiaoyu.huang.blood_invalid")
                    .withStyle(ChatFormatting.RED), true);
            return false;
        }
        ServerPlayer dead = body.level().getServer() == null ? null
                : body.level().getServer().getPlayerList().getPlayer(body.getPlayerUuid());
        // 必须「本局真的死过」：中途观战加入 / 被附身（POSSESSING 也是 SPECTATOR）/
        // 上一局遗留的尸体，都不在这张表里，一律拒绝
        if (dead == null || !BloodRules.eligible(body.getUUID().equals(CONFIRMED_BODY.get(dead.getUUID())),
                GameUtils.isPlayerEliminated(dead), dead.isSpectator(), MatchRestStateApi.isResting(dead))
                || data.hasBloodTarget(dead.getUUID()) || Traitors.isTraitor(dead.getUUID())) {
            caster.displayClientMessage(Component.translatable("message.xiaoyu.huang.blood_invalid")
                    .withStyle(ChatFormatting.RED), true);
            return false;
        }
        // 休息区可能跨维度。始终按当前对局名册查 UUID，不接受已经退出对局的旁观者。
        SRERole deadRole = match.getRole(dead.getUUID());
        boolean civilian = deadRole != null && deadRole.isInnocent() && !deadRole.isVigilanteTeam();
        if (!civilian) {
            XiaoyuAddon.LOGGER.info("[xiaoyu] 万业真血拒绝：目标={} 职业={} 世界={} 旁观={}",
                    dead.getName().getString(),
                    deadRole == null ? "null" : deadRole.getIdentifier().toString(),
                    dead.level().dimension().location(),
                    dead.isSpectator());
            caster.displayClientMessage(Component.translatable("message.xiaoyu.huang.blood_not_civilian")
                    .withStyle(ChatFormatting.RED), true);
            return false;
        }

        SRERole original = deadRole;
        // 通报里的职业名必须是**可翻译组件**（2026-11-02 用户报「全局消息后面的职业是英文」）：
        // SRERole#getName() 返回的是 translatable("announcement.star.role.<path>")，把它原样塞进
        // 翻译参数里，客户端收到后按玩家自己的语言解析。以前在这里调 getString()：服务端没有
        // 客户端语言表，只能拿到 en_us（或原始键名），所以玩家看到「(...)」里是英文职业名。
        Component originalName = original.getName();
        // 商品派发（用户定案 2026-11-01，15:36 明确「还是要给的」）：刀是保底，谁都有；商店另外算。
        // 有商店 → 商店里每样物品给一个（保留职业之后商店本身也还能买，相当于先给一份起手货）；
        // 没商店 → 空表，只给刀。
        List<ItemStack> shopGifts = new ArrayList<>();
        // ⚠️ SRERole#getShopEntries() 可以返回 null（实测 noellesroles:veteran 就是 null）。
        // 直接 for-each 会 NPE，而这个异常发生在 Fabric 的右键回调里，会被「Failed to handle packet ... suppressing error」
        // 吞掉 —— 玩家的体验就是「右键尸体毫无反应、第二个人拉不起来」。
        // 2026-11-01 实机日志：WanyeBloodMechanic.java:165 NPE（第五轮曾把这里的 null 守卫删掉，回归）。
        // 现在的口径：复活是主功能、送商品是附赠，附赠取失败一律按「没有商店」处理，绝不拖死复活。
        try {
            // ⚠️ 不能直接调 original.getShopEntries()。官方的「这个角色有哪些商品」是三路解析的
            // （io.wifi.starrailexpress.game.ShopContent#getShopEntries，:116-134）：
            //   ① role.getShopEntries() 覆写（少数角色：怀旧者、愚者、赌徒…）
            //   ② ShopContent.customEntries（RoleShopHandler 注册的一大票角色：蛋糕师、飞行员、潜水员…）
            //   ③ 杀手阵营 → 默认刀包
            // 只走 ① 会让「商店里明明有货」的角色（例如蛋糕师）一件都发不出来 —— 2026-11-01 实测就是这样。
            List<ShopEntry> entries = ShopContent.getShopEntries(original.identifier());
            if (entries != null) {
                for (ShopEntry entry : entries) {
                    ItemStack stack = entry.stack().copy();
                    if (!stack.isEmpty()) {
                        stack.setCount(1);
                        shopGifts.add(stack);
                    }
                }
            }
        } catch (RuntimeException t) {
            XiaoyuAddon.LOGGER.warn("[荒] 读取 {} 的商店失败，按「没有商店」处理: {}",
                    original.getIdentifier(), t.toString());
        }
        XiaoyuAddon.LOGGER.info("[荒] 万业真血：{} 的商店商品解析出 {} 件（各发一份）",
                original.getIdentifier(), shopGifts.size());

        SREPlayerShopComponent casterShop = SREPlayerShopComponent.KEY.get(caster);
        if (casterShop.balance < BLOOD_COST) {
            XiaoyuAddon.LOGGER.info("[荒] 万业真血：{} 金币不足（{} < {}），拒绝施放",
                    caster.getGameProfile().getName(), casterShop.balance, BLOOD_COST);
            caster.displayClientMessage(Component.translatable("message.xiaoyu.huang.blood_no_money",
                    BLOOD_COST).withStyle(ChatFormatting.RED), true);
            return false;
        }

        // 两个维度分别防止一名荒嵌套拉起多人，以及同一目标被两个入口抢占。
        if (!ACTIVE_CASTERS.add(caster.getUUID())) return false;
        try {
            if (!REVIVING.add(dead.getUUID())) return false;
            try {
                return revive(caster, dead, body, data, casterShop, original, originalName, shopGifts);
            } finally {
                REVIVING.remove(dead.getUUID());
            }
        } finally {
            ACTIVE_CASTERS.remove(caster.getUUID());
        }
    }

    private static boolean revive(ServerPlayer caster, ServerPlayer dead, PlayerBodyEntity body,
                                  HuangRoleData data, SREPlayerShopComponent casterShop, SRERole original,
                                  Component originalName, List<ItemStack> shopGifts) {
        // 预扣避免复活回调同时消费余额。官方入口会把休息区玩家迁回对局维度。
        boolean revived = BloodRules.settle(BLOOD_COST, delta -> casterShop.award(delta, LedgerCategory.MODIFIER_EFFECT),
                () -> GameUtils.revivePlayer(dead, body.getX(), body.getY(), body.getZ()),
                () -> dead.level() == caster.level() && !MatchRestStateApi.isResting(dead)
                        && PlayerParticipation.isActive(dead),
                failure -> XiaoyuAddon.LOGGER.error("[荒] 官方复活回调异常，核对目标状态 {}", dead.getUUID(), failure));
        if (!revived) {
            casterShop.sync();
            XiaoyuAddon.LOGGER.warn("[荒] 复活未完成，已退还金币并保留名额 {}", dead.getUUID());
            return false;
        }

        // 先提交本局归属与名额，通知失败也不能再次复活或重复发放。
        CONFIRMED_BODY.remove(dead.getUUID());
        Traitors.mark(dead.getUUID(), caster.getUUID(), original.identifier());
        data.addBloodTarget(dead.getUUID());
        casterShop.sync();
        dead.setHealth(dead.getMaxHealth());
        discardBodiesOf(dead, body);
        dead.getInventory().clearContent();
        SREPlayerShopComponent shop = SREPlayerShopComponent.KEY.get(dead);
        shop.replaceBalance(0, LedgerCategory.MODIFIER_EFFECT);
        shop.sync();

        // 阵营改成杀手侧（2026-11-01 用户定案：方案 B —— **不换职业**）。
        // 官方的阵营和技能表都挂在同一个 SRERole 对象上 ⇒ 换职业必然丢技能（旧实现换 to
        // xiaoyu:huang_thrall 就是这个问题）。现在保留原职业，只把「他算哪边的人」记进
        // Traitors，由 mixin\TraitorFactionMixin / TraitorXiaoNaoMixin 在读取点按玩家改写：
        //   胜负人头、isKillerTeam、队友可见、小脑豁免。
        // 名单必须立刻同步：客户端靠它判「谁是杀手侧」（本能高亮、结算名单分栏）。
        // 不同步的话服务端内部判定是对的，但玩家屏幕上他还是好人 —— 见 TraitorListS2C / TraitorRosterClient。
        Traitors.sync(dead.getServer());
        // SRE 5.0.0 的职业视图是按观察者快照下发的（RoleVisibilityService v2），
        // 「谁是杀手队友」也写在这份快照里；名单变了必须让官方重发一次，否则在线的杀手/倒戈者
        // 客户端要等下一次触发同步才会看到新倒戈者的名牌与队友标记（见 RoleVisibilityTraitorMixin）。
        io.wifi.starrailexpress.cca.SRERoleWorldComponent.KEY.get(dead.level()).sync();
        XiaoyuAddon.LOGGER.info("[荒] 万业真血：{} 加入杀手侧（保留职业 {}）",
                dead.getGameProfile().getName(), original.getIdentifier());
        // 对局回放的「阵营」不是现算的：GameReplayManager 在开赛时把 UUID→职业 id 存进
        // GameReplayData#playerRoles，结束时 generateReplay 再按 id 查角色对象分栏
        // （isInnocent → 平民栏、canUseKiller → 杀手栏、其余 → 中立栏）。
        // 这里把他在回放里的 id 换成 xiaoyu:huang_thrall（一个「非好人、非杀手」的中立职业，名字叫倒戈者），
        // 回放就会把他排进中立栏 —— 2026-11-01 用户要求（「阵营栏变成中立」）。
        if (RoleRuntime.replay() != null && RoleRuntime.replay().currentReplayData != null) {
            java.util.Map<UUID, String> replayRoles = RoleRuntime.replay().currentReplayData.getPlayerRoles();
            if (replayRoles != null) {
                replayRoles.put(dead.getUUID(), HuangRoles.THRALL_ID.toString());
            }
        }
        // 官方 KILLER 默认物品是空的，必须手动发刀（AGENTS §6.6）
        give(dead, new ItemStack(TMMItems.KNIFE));
        // 收纳袋（官方商店文案里「收纳袋」就是原版 Items.BUNDLE）：旧背包被清空了，
        // 给一个方便把刀和起手货收进去（2026-11-02 用户要求「除了给一把刀商店反馈，再加上收纳袋」）。
        give(dead, new ItemStack(Items.BUNDLE));
        for (ItemStack gift : shopGifts) {
            give(dead, gift);
        }

        // 占名额与扣款已在流程开头完成（见上），这里只发提示与通报。
        dead.displayClientMessage(Component.translatable("message.xiaoyu.huang.blood_target_self")
                .withStyle(ChatFormatting.DARK_RED), false);
        caster.displayClientMessage(Component.translatable("message.xiaoyu.huang.blood_used",
                dead.getGameProfile().getName()).withStyle(ChatFormatting.DARK_RED), false);
        if (caster.level().getServer() != null) {
            // 全场通报改成「窗口提示」：照纵火犯开局那种 {@code BroadcastMessageS2CPacket}
            // （官方 BroadcastCommand.BroadcastMessage 就是它），客户端会弹一个居中的大窗口，
            // 比聊天栏一行字醒目得多（2026-11-02 用户要求）。
            Component announce = Component.translatable("message.xiaoyu.huang.blood_announce",
                    dead.getGameProfile().getName(), originalName).withStyle(ChatFormatting.DARK_RED);
            for (ServerPlayer online : caster.level().getServer().getPlayerList().getPlayers()) {
                ServerPlayNetworking.send(online, new BroadcastMessageS2CPacket(announce));
            }
        }
        XiaoyuAddon.LOGGER.info("[荒] 万业真血：{} 拉起了 {}", caster.getGameProfile().getName(),
                dead.getGameProfile().getName());
        return true;
    }

    /**
     * 清掉这名死者的**全部**尸体。
     *
     * <p>正常一局只会有一具；但重复判死或外部系统补刀时会出现第二具，留下来就能被再右键一次，
     * 于是同一个人被复活两次、金币扣两次（2026-12-06 用户报的现象）。
     */
    private static void discardBodiesOf(ServerPlayer dead, PlayerBodyEntity clicked) {
        if (clicked != null && !clicked.isRemoved()) {
            clicked.discard();
        }
        if (dead == null || dead.level() == null) {
            return;
        }
        net.minecraft.world.phys.AABB area = dead.getBoundingBox().inflate(48.0D);
        for (PlayerBodyEntity other : dead.level().getEntitiesOfClass(PlayerBodyEntity.class, area)) {
            if (other != clicked && dead.getUUID().equals(other.getPlayerUuid())) {
                other.discard();
            }
        }
    }

    private static void give(ServerPlayer player, ItemStack stack) {
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }
    }
}
