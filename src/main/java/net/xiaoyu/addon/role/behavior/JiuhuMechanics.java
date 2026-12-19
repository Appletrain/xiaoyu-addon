package net.xiaoyu.addon.role.behavior;

import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import io.wifi.starrailexpress.contract.economy.EconomyEvents.LedgerCategory;

import com.habitrain.core.api.MatchRestStateApi;
import com.habitrain.core.api.role.v3.RoleChangeApi;
import com.habitrain.core.api.role.v3.RoleChangeCause;
import com.habitrain.core.api.role.v3.RoleChangeResult;
import com.habitrain.core.api.role.v3.RoleKey;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.cca.SREPlayerMoodComponent;
import io.wifi.starrailexpress.cca.SREPlayerShopComponent;
import io.wifi.starrailexpress.cca.SREPlayerTaskComponent;
import io.wifi.starrailexpress.content.entity.PlayerBodyEntity;
import io.wifi.starrailexpress.content.item.CocktailItem;
import io.wifi.starrailexpress.game.GameUtils;
import io.wifi.starrailexpress.index.TMMItems;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.HoneyBottleItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PotionItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.entity.AddonEntities;
import net.xiaoyu.addon.entity.JiuhuTombstoneEntity;
import org.agmas.noellesroles.component.DeathPenaltyComponent;
import org.agmas.noellesroles.init.ModItems;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.xiaoyu.addon.role.action.JiuhuGomoku;
import net.xiaoyu.addon.role.catalog.JiuhuRoles;
import net.xiaoyu.addon.role.state.JiuhuRoleData;
/**
 * 酒狐的全部**服务端规则**：喂食、认主、好感、死亡→墓碑、复活。
 *
 * <p>设计见 {@code docs/jiuhu-design.md} §4–§6。这里是纯逻辑，事件接线在
 * {@link net.xiaoyu.addon.event.JiuhuEvents}，客户端表现自己另写。
 *
 * <h2>死亡链路（§4 铁律自检的结论）</h2>
 * 走的是 **A 官方判死**（{@code GameUtils.killPlayer}）：酒狐是玩家，不是生物，
 * 所以不存在「原版死亡」这条路。我们只在 **判死之后** 的 {@code OnPlayerDeath} 里善后
 * （清背包、生成墓碑、锁相机），**不**碰 {@code ALLOW_DAMAGE}，也**不**自己调
 * {@code player.die()} / {@code setHealth(0)}。
 *
 * <p>「复活」用的是官方 {@link GameUtils#revivePlayer} —— 和本工程荒的万业真血同一套，
 * 它会把 DeathPenalty（相机锁）、除颤器、重生点一并复位。
 */
public final class JiuhuMechanics {

    private record TombRecord(UUID tombId, UUID masterId, ResourceKey<Level> dimension) {
    }

    /** 活跃墓碑索引（用于主人死亡/掉线/离席时即使酒狐离线也能立刻清除墓碑）。 */
    private static final Map<UUID, TombRecord> ACTIVE_TOMBS = new ConcurrentHashMap<>();
    /** 在线认主记录（foxId -> masterId），保证离线酒狐也能在主人消失时落账并待上线补清。 */
    private static final Map<UUID, UUID> FOX_TO_MASTER = new ConcurrentHashMap<>();
    /** 离线酒狐待补清账本（foxId -> 是否原本处于墓碑等复活状态）。 */
    private static final Map<UUID, Boolean> PENDING_MASTER_GONE_ON_JOIN = new ConcurrentHashMap<>();
    /** 本局已作废墓碑 UUID，区块延迟加载时由 {@link JiuhuTombstoneEntity#tick()} 立刻销毁。 */
    private static final Set<UUID> INVALIDATED_TOMBS = ConcurrentHashMap.newKeySet();

    /** 当前酒狐能吃：有「吃东西」任务。 */
    private static final int KIND_EAT = 1;
    /** 当前酒狐能喝：有「喝水」任务。 */
    private static final int KIND_DRINK = 2;

    private JiuhuMechanics() {
    }

    public static void startRound(ServerLevel level) {
        ACTIVE_TOMBS.clear();
        FOX_TO_MASTER.clear();
        PENDING_MASTER_GONE_ON_JOIN.clear();
        INVALIDATED_TOMBS.clear();
        AddonRoundCleanup.beginRound(level);
    }

    public static void endRound(ServerLevel level) {
        // 回合令牌与清扫统一由 AddonRoundCleanup 管理，这里保留方法签名以兼容既有事件钩子。
    }

    public static void clearRounds(MinecraftServer server) {
        ACTIVE_TOMBS.clear();
        FOX_TO_MASTER.clear();
        PENDING_MASTER_GONE_ON_JOIN.clear();
        INVALIDATED_TOMBS.clear();
        BEGGING.clear();
        FROM_CAKE.clear();
    }

    public static UUID currentRound(ServerLevel level) {
        return AddonRoundCleanup.roundId(level);
    }

    public static boolean isTombstoneInvalidated(UUID tombId) {
        return tombId != null && INVALIDATED_TOMBS.contains(tombId);
    }

    // ============================================================
    // 开局：清背包（保留钥匙/信件）、清金币、登场台词
    // ============================================================

    /**
     * 酒狐被分配时的初始化。
     *
     * <p>用户定案（m00470 第 16 条）：官方的房间钥匙与信件**不要清**，其它全清；
     * 金币归零。用 {@link JiuhuRoleData#isInitialized()} 做幂等，避免换职业/重发角色时反复清包。
     */
    public static void onAssigned(ServerPlayer player) {
        JiuhuRoleData data = JiuhuRoles.data(player);
        if (data == null) {
            return;
        }
        // 背包与金币只在「开局分到酒狐」时清理；吃蛋糕变来的由 transformIntoFox 自己洗背包
        // （2026-11-30 定案：只留钥匙与信），但金币不动 —— 蛋糕不是随机分角色。
        boolean fromCake = FROM_CAKE.remove(player.getUUID());
        if (!data.isInitialized() && !fromCake) {
            stripInventoryExceptRoomKit(player);
            SREPlayerShopComponent shop = SREPlayerShopComponent.KEY.get(player);
            if (shop != null) {
                shop.replaceBalance(0, LedgerCategory.MODIFIER_EFFECT);
                shop.sync();
            }
        }
        if (!data.isInitialized()) {
            data.setInitialized(true);
            data.sync();
        }
        JiuhuLines.speak(player, fromCake ? "cake" : "join");
    }

    /** 吃蛋糕变成酒狐的玩家（onAssigned 里据此跳过清背包）。 */
    private static final java.util.Set<UUID> FROM_CAKE =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** 清掉除「房间钥匙 / 信件」以外的全部物品（含护甲与副手）。 */
    private static void stripInventoryExceptRoomKit(ServerPlayer player) {
        Inventory inv = player.getInventory();
        // 先把要留的两样捞出来，再一次清空 —— 不去碰 compartment 的内部结构，
        // 1.21.1 的 Inventory 是 items/armor/offhand 三块，逐块改很容易漏副手。
        java.util.List<ItemStack> keep = new java.util.ArrayList<>();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.is(TMMItems.KEY) || stack.is(ModItems.LETTER_ITEM)) {
                keep.add(stack);
            }
        }
        inv.clearContent();
        for (ItemStack stack : keep) {
            inv.add(stack);
        }
        inv.setChanged();
    }

    // ============================================================
    // 喂食（§4.1）
    // ============================================================

    /**
     * 当前酒狐「能被喂」的种类位掩码。
     *
     * <p>B2 的硬门槛：只有刷到「吃东西 / 喝水」任务时才算数。注意要看**未完成**的任务 ——
     * 完成了但还没被任务循环移除的那几 tick 里不该再被喂。
     */
    private static int feedableKind(ServerPlayer fox) {
        SREPlayerTaskComponent tasks = SREPlayerTaskComponent.KEY.get(fox);
        if (tasks == null || tasks.tasks == null) {
            return 0;
        }
        int kind = 0;
        SREPlayerTaskComponent.TrainTask eat = tasks.tasks.get(SREPlayerTaskComponent.Task.EAT);
        if (eat != null && !eat.isFulfilled(fox)) {
            kind |= KIND_EAT;
        }
        SREPlayerTaskComponent.TrainTask drink = tasks.tasks.get(SREPlayerTaskComponent.Task.DRINK);
        if (drink != null && !drink.isFulfilled(fox)) {
            kind |= KIND_DRINK;
        }
        return kind;
    }

    /** 是不是「喝的」：鸡尾酒 / 药水 / 蜂蜜瓶（SRE 的 tmm$eat 也是这三类）。 */
    private static boolean isDrink(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        return stack.getItem() instanceof CocktailItem
                || stack.getItem() instanceof PotionItem
                || stack.getItem() instanceof HoneyBottleItem;
    }

    /** 是不是「吃的」：带 FOOD 数据组件，且不是喝的（蜂蜜瓶两者都有，按喝的算）。 */
    private static boolean isFood(ItemStack stack) {
        return !stack.isEmpty() && !isDrink(stack) && stack.has(DataComponents.FOOD);
    }

    /** 给事件层用：这份物品算不算「吃的或喝的」（酒狐自己吃就靠它拦）。 */
    public static boolean isEdibleOrDrinkable(ItemStack stack) {
        return isDrink(stack) || isFood(stack);
    }

    /** 给 tick 用：这个酒狐现在是不是在「想吃 / 想喝」（刷到了未完成的吃喝任务）。 */
    public static boolean isBegging(ServerPlayer fox) {
        return feedableKind(fox) != 0;
    }

    /**
     * 处理一次右键投喂。
     *
     * @return {@link InteractionResult#SUCCESS} = 喂上了（正确或喂错都算「发生了投喂」）；
     *         {@link InteractionResult#PASS} = 不是喂食场景，交回原版
     */
    public static InteractionResult tryFeed(ServerPlayer feeder, ServerPlayer fox, ItemStack stack) {
        if (feeder == null || fox == null || feeder == fox) {
            return InteractionResult.PASS;
        }
        if (feeder.level() != fox.level()
                || !GameUtils.isGameRunning(fox.level())
                || !PlayerParticipation.isActive(feeder)
                || !PlayerParticipation.isActive(fox)
                || MatchRestStateApi.isResting(feeder)
                || MatchRestStateApi.isResting(fox)) {
            return InteractionResult.PASS;
        }
        JiuhuRoleData data = JiuhuRoles.data(fox);
        if (data == null) {
            return InteractionResult.PASS;
        }
        boolean drink = isDrink(stack);
        boolean food = isFood(stack);
        if (!drink && !food) {
            return InteractionResult.PASS;
        }
        int kind = feedableKind(fox);
        if (kind == 0) {
            // B2：没刷到吃喝任务时不能被投喂。
            // 这里必须 SUCCESS 而不是 PASS——PASS 会让原版继续走「使用物品」，喂食者会把自己的食物吃掉。
            feeder.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.not_hungry"), true);
            return InteractionResult.SUCCESS;
        }

        boolean correct = (drink && (kind & KIND_DRINK) != 0) || (food && (kind & KIND_EAT) != 0);

        // 东西确实递过去了：无论对错都消耗 1 个（创造模式不消耗）
        if (!feeder.getAbilities().instabuild) {
            stack.shrink(1);
        }

        UUID feederId = feeder.getUUID();
        if (correct) {
            // 让官方任务循环照常结算（+mood、完成提示、onFinishQuest）
            SREPlayerTaskComponent tasks = SREPlayerTaskComponent.KEY.get(fox);
            if (tasks != null) {
                if (drink) {
                    tasks.drinkCocktail();
                } else {
                    tasks.eatFood();
                }
            }
            boolean firstTime = data.addFedBy(feederId);
            if (feederId.equals(data.getMaster())) {
                boolean up = data.addFavorability();
                data.sync();
                if (up) {
                    JiuhuLines.speak(fox, "favor_up");
                    announceLevelUp(fox, data);
                } else {
                    JiuhuLines.speak(fox, "feed");
                }
            } else {
                data.sync();
                JiuhuLines.speak(fox, "feed");
                if (firstTime) {
                    fox.displayClientMessage(Component.translatable(
                            "message.xiaoyu.jiuhu.first_feed", feeder.getName().getString()), true);
                }
            }
        } else {
            // 喂错：只有当前主人会被扣好感（最低 Lv1），其它人喂错只是白喂一次
            if (feederId.equals(data.getMaster()) && data.reduceFavorability()) {
                data.sync();
            }
            JiuhuLines.speak(fox, "favor_down");
            feeder.displayClientMessage(Component.translatable(
                    "message.xiaoyu.jiuhu.wrong_food"), true);
        }
        return InteractionResult.SUCCESS;
    }

    /** 升级瞬间的提示（Lv3 五子棋顺手可玩 / Lv5 发蛋糕）。 */
    private static void announceLevelUp(ServerPlayer fox, JiuhuRoleData data) {
        int level = data.getFavorability();
        fox.displayClientMessage(Component.translatable(
                "message.xiaoyu.jiuhu.level_up", level), true);
        if (level >= JiuhuRoleData.MAX_FAVORABILITY) {
            JiuhuLines.speak(fox, "max_level");
            giveCake(fox, data);
        }
    }

    /**
     * 吃蛋糕 → 直接变成一只新的酒狐（设计 §8，用户 m00798 F3「直接切换」）。
     *
     * <p>关键点：**不影响原来那只酒狐**。用户定案「每个酒狐有各自的主人」，
     * 所以这里只给吃蛋糕的人重建一份 {@link JiuhuRoleData}（没有主人、好感 0），
     * 原来那只的 master/好感/墓碑一概不动。
     */
    public static boolean transformIntoFox(ServerPlayer target) {
        if (target == null || !GameUtils.isGameRunning(target.level())
                || !PlayerParticipation.isActive(target) || MatchRestStateApi.isResting(target)) {
            return false;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(target.level());
        if (JiuhuRoles.isJiuhu(game, target)) {
            target.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.already_fox"), true);
            return false;
        }
        FROM_CAKE.add(target.getUUID());
        RoleChangeResult result;
        try {
            result = RoleChangeApi.instance().transform(
                    target, RoleKey.of(JiuhuRoles.JIUHU_ID), RoleChangeCause.CONVERSION);
        } catch (Throwable t) {
            FROM_CAKE.remove(target.getUUID());
            XiaoyuAddon.LOGGER.warn("[xiaoyu] 酒狐蛋糕变身异常: target={}", target.getGameProfile().getName(), t);
            return false;
        }
        FROM_CAKE.remove(target.getUUID());
        if (result == null || !result.success()) {
            XiaoyuAddon.LOGGER.warn("[xiaoyu] 酒狐蛋糕变身失败: target={}, msg={}",
                    target.getGameProfile().getName(), result == null ? "null" : result.message());
            return false;
        }
        // 2026-11-30 小鱼定案：吃蛋糕变的也要清空原职业物品（只留钥匙与信）——
        // 不清的话，杀手吃蛋糕会带着刀和枪变成平民酒狐，等于白送装备。
        stripInventoryExceptRoomKit(target);
        target.containerMenu.broadcastChanges();
        FOX_TO_MASTER.remove(target.getUUID());
        PENDING_MASTER_GONE_ON_JOIN.remove(target.getUUID());
        JiuhuRoleData data = JiuhuRoles.data(target);
        if (data != null) {
            // 新个体：没有主人、好感 0、没有棋盘/墓碑/蛋糕
            data.resetForNewRound();
            data.setInitialized(true);
            data.sync();
        }
        target.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.became_fox"), true);
        return true;
    }

    /**
     * Lv5 蛋糕（设计 §8）：只发一次，掉地上也能被任何人捡走使用。
     *
     * <p>为什么给物品而不是技能：用户定案「丢给别人使用」——必须是能看见、能丢掉的东西。
     */
    public static void giveCake(ServerPlayer fox, JiuhuRoleData data) {
        if (data == null || data.isCakeGranted()) {
            return;
        }
        data.setCakeGranted(true);
        data.sync();
        ItemStack cake = new ItemStack(net.xiaoyu.addon.item.AddonItems.JIUHU_CAKE);
        if (!fox.getInventory().add(cake)) {
            fox.drop(cake, false);
        }
        fox.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.cake_granted"), true);
    }

    // ============================================================
    // 认主（§4.2）
    // ============================================================

    /**
     * E 面板点头像 → 认主。
     *
     * <p>服务端全部校验：我是酒狐、还没有主人、目标确实喂过我、目标还活着。
     * 主人健在时**不能换绑**（用户定案）。
     */
    public static boolean bindMaster(ServerPlayer fox, UUID targetId) {
        if (fox == null || targetId == null || !GameUtils.isGameRunning(fox.level())
                || !PlayerParticipation.isActive(fox) || MatchRestStateApi.isResting(fox)
                || !JiuhuRoles.isJiuhu(SREGameWorldComponent.KEY.get(fox.level()), fox)) {
            return false;
        }
        JiuhuRoleData data = JiuhuRoles.data(fox);
        if (data == null) {
            return false;
        }
        if (data.hasMaster()) {
            fox.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.already_bound"), true);
            return false;
        }
        if (!data.isFedBy(targetId)) {
            return false;
        }
        ServerPlayer target = fox.getServer() == null ? null
                : fox.getServer().getPlayerList().getPlayer(targetId);
        if (target == null || target == fox || target.level() != fox.level()
                || !PlayerParticipation.isActive(target) || MatchRestStateApi.isResting(target)) {
            return false;
        }
        data.setMaster(targetId);
        FOX_TO_MASTER.put(fox.getUUID(), targetId);
        PENDING_MASTER_GONE_ON_JOIN.remove(fox.getUUID());
        // Lv1 = 墓碑解锁；喂食者那一次只给「绑定资格」，所以这里补到 1
        if (data.getFavorability() < 1) {
            data.setFavorability(1);
        }
        data.sync();

        target.displayClientMessage(Component.translatable(
                "message.xiaoyu.jiuhu.became_master", fox.getName().getString()), true);
        fox.displayClientMessage(Component.translatable(
                "message.xiaoyu.jiuhu.bound_to", target.getName().getString()), true);
        JiuhuLines.speak(fox, "bind");
        return true;
    }

    /**
     * 主人死亡 / 退服 / 角色离席。
     *
     * <p>用户定案（m00470 第 8 条）：主人没了，酒狐就可以重新选主人；
     * 但如果酒狐此刻正躺在墓碑里等复活 —— 墓碑直接失效，她保持真死（不可能复活了）。
     * 若酒狐此刻离线，仍立即清场内残留墓碑并登记待上线补清账本，避免上线后遗留死锁或陈旧墓碑。</p>
     */
    public static void onMasterGone(MinecraftServer server, UUID masterId) {
        if (server == null || masterId == null) {
            return;
        }
        Set<UUID> orphanedTombFoxes = ConcurrentHashMap.newKeySet();

        // ① 按索引清理已登记的活跃墓碑（无论酒狐是否在线，也无论主/客是否刚下线）
        Iterator<Map.Entry<UUID, TombRecord>> tombIt = ACTIVE_TOMBS.entrySet().iterator();
        while (tombIt.hasNext()) {
            Map.Entry<UUID, TombRecord> entry = tombIt.next();
            TombRecord rec = entry.getValue();
            if (!masterId.equals(rec.masterId())) {
                continue;
            }
            tombIt.remove();
            INVALIDATED_TOMBS.add(rec.tombId());
            orphanedTombFoxes.add(entry.getKey());
            ServerLevel tombLevel = server.getLevel(rec.dimension());
            if (tombLevel != null) {
                Entity e = tombLevel.getEntity(rec.tombId());
                if (e != null) {
                    e.discard();
                }
            }
        }

        // ② 兜底扫描所有已加载世界里的归属墓碑实体（兼容存档重加载后未进入内存索引的情况）
        for (ServerLevel lvl : server.getAllLevels()) {
            for (JiuhuTombstoneEntity tomb : lvl.getEntities(
                    AddonEntities.JIUHU_TOMBSTONE, t -> masterId.equals(t.getMasterId()))) {
                INVALIDATED_TOMBS.add(tomb.getUUID());
                if (tomb.getOwnerId() != null) {
                    orphanedTombFoxes.add(tomb.getOwnerId());
                    ACTIVE_TOMBS.remove(tomb.getOwnerId());
                }
                tomb.discard();
            }
        }

        Set<UUID> handledOnline = ConcurrentHashMap.newKeySet();
        for (ServerPlayer fox : server.getPlayerList().getPlayers()) {
            if (!JiuhuRoles.isJiuhu(SREGameWorldComponent.KEY.get(fox.level()), fox)) {
                continue;
            }
            JiuhuRoleData data = JiuhuRoles.data(fox);
            boolean linked = data != null && masterId.equals(data.getMaster());
            boolean tombOrphaned = orphanedTombFoxes.contains(fox.getUUID());
            if (!linked && !tombOrphaned) {
                continue;
            }
            handledOnline.add(fox.getUUID());
            FOX_TO_MASTER.remove(fox.getUUID(), masterId);
            boolean hadTomb = tombOrphaned || (data != null && data.getTombstone() != null);
            if (hadTomb) {
                if (data != null) {
                    discardTombstone(fox, data);
                }
                DeathPenaltyComponent penalty = DeathPenaltyComponent.KEY.get(fox);
                if (penalty != null) {
                    penalty.clearAll();
                    penalty.sync();
                }
                fox.displayClientMessage(Component.translatable(
                        "message.xiaoyu.jiuhu.master_gone_dead"), false);
            } else if (data != null) {
                data.setMaster(null);
                data.setFavorability(0);
                data.sync();
                fox.displayClientMessage(Component.translatable(
                        "message.xiaoyu.jiuhu.master_gone_rebind"), false);
            }
        }

        // ③ 登记离线的受影响酒狐，待其重连同局时补清角色数据 / 死亡惩罚
        for (UUID foxId : orphanedTombFoxes) {
            FOX_TO_MASTER.remove(foxId, masterId);
            if (!handledOnline.contains(foxId)) {
                PENDING_MASTER_GONE_ON_JOIN.put(foxId, Boolean.TRUE);
            }
        }
        Iterator<Map.Entry<UUID, UUID>> bindIt = FOX_TO_MASTER.entrySet().iterator();
        while (bindIt.hasNext()) {
            Map.Entry<UUID, UUID> entry = bindIt.next();
            if (!masterId.equals(entry.getValue())) {
                continue;
            }
            UUID foxId = entry.getKey();
            bindIt.remove();
            if (!handledOnline.contains(foxId)) {
                PENDING_MASTER_GONE_ON_JOIN.putIfAbsent(foxId, Boolean.FALSE);
            }
        }
    }

    /** 玩家重连上线时补清其离线期间因主人死亡/退服而失效的酒狐状态或墓碑惩罚。 */
    public static void onPlayerJoin(ServerPlayer player) {
        if (player == null) {
            return;
        }
        Boolean orphanedTomb = PENDING_MASTER_GONE_ON_JOIN.remove(player.getUUID());
        if (orphanedTomb == null) {
            return;
        }
        JiuhuRoleData data = JiuhuRoles.data(player);
        boolean activeFox = GameUtils.isGameRunning(player.level())
                && JiuhuRoles.isJiuhu(SREGameWorldComponent.KEY.get(player.level()), player);
        if (!activeFox) {
            if (orphanedTomb) {
                DeathPenaltyComponent penalty = DeathPenaltyComponent.KEY.get(player);
                if (penalty != null && penalty.hasPenalty()) {
                    penalty.clearAll();
                    penalty.sync();
                }
            }
            if (data != null && data.getTombstone() != null) {
                discardTombstone(player, data);
            }
            return;
        }
        boolean hadTomb = orphanedTomb || (data != null && data.getTombstone() != null);
        if (hadTomb) {
            if (data != null) {
                discardTombstone(player, data);
            }
            DeathPenaltyComponent penalty = DeathPenaltyComponent.KEY.get(player);
            if (penalty != null) {
                penalty.clearAll();
                penalty.sync();
            }
            player.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.master_gone_dead"), false);
        } else if (data != null && data.hasMaster()) {
            data.setMaster(null);
            data.setFavorability(0);
            data.sync();
            player.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.master_gone_rebind"), false);
        }
    }

    /** 酒狐被转职/剥除职业时立刻拆除其棋盘与墓碑、解除墓碑惩罚并清理跟踪表。 */
    public static void onFoxRoleRemoved(ServerPlayer fox) {
        if (fox == null) {
            return;
        }
        UUID foxId = fox.getUUID();
        BEGGING.remove(foxId);
        FOX_TO_MASTER.remove(foxId);
        PENDING_MASTER_GONE_ON_JOIN.remove(foxId);
        JiuhuGomoku.clearBoard(fox);
        boolean hadTomb = false;
        TombRecord tracked = ACTIVE_TOMBS.remove(foxId);
        if (tracked != null) {
            INVALIDATED_TOMBS.add(tracked.tombId());
            if (fox.getServer() != null) {
                ServerLevel tombLevel = fox.getServer().getLevel(tracked.dimension());
                if (tombLevel != null) {
                    Entity entity = tombLevel.getEntity(tracked.tombId());
                    if (entity != null) {
                        entity.discard();
                    }
                }
            }
            hadTomb = true;
        }
        JiuhuRoleData data = JiuhuRoles.data(fox);
        if (data != null) {
            if (data.getTombstone() != null) {
                hadTomb = true;
            }
            discardTombstone(fox, data);
            data.resetForNewRound();
            data.sync();
        }
        if (hadTomb) {
            DeathPenaltyComponent penalty = DeathPenaltyComponent.KEY.get(fox);
            if (penalty != null) {
                penalty.clearAll();
                penalty.sync();
            }
        }
    }

    // ============================================================
    // 主动索要（刷到吃喝任务时喊一嗓子）
    // ============================================================

    /** 上一 tick 是否已经在「想吃想喝」——用来只在**刚刷到**任务时喊一次。 */
    private static final java.util.Map<UUID, Boolean> BEGGING =
            new java.util.concurrent.ConcurrentHashMap<>();

    public static void tickBegging(MinecraftServer server) {
        if (server == null) {
            return;
        }
        for (ServerPlayer fox : server.getPlayerList().getPlayers()) {
            if (!JiuhuRoles.isJiuhu(
                    io.wifi.starrailexpress.cca.SREGameWorldComponent.KEY.get(fox.level()), fox)) {
                BEGGING.remove(fox.getUUID());
                continue;
            }
            boolean now = isBegging(fox);
            Boolean before = BEGGING.put(fox.getUUID(), now);
            if (now && !Boolean.TRUE.equals(before)) {
                JiuhuLines.speak(fox, "beg");
                fox.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.begging"), true);
            }
        }
    }

    // ============================================================
    // 死亡 → 墓碑（§6）
    // ============================================================

    /**
     * 酒狐阵亡后的善后。
     *
     * <p>时序（很重要）：官方 {@code killPlayer} 里**先**生成尸体、**再**切旁观、
     * **最后**才发 {@code OnPlayerDeath}。所以这里能安全地按 UUID 找到并移除尸体。
     */
    public static void onFoxDeath(ServerPlayer fox) {
        JiuhuRoleData data = JiuhuRoles.data(fox);
        if (data != null && data.getTombstone() != null) {
            discardTombstone(fox, data);
        }
        removeCorpses(fox);
        ServerLevel level = fox.serverLevel();
        UUID round = currentRound(level);

        // 阵亡不清背包、不清金币：小鱼 2026-11-29 明确「不清」
        // （阵亡=官方 killPlayer，走旁观；不是原版死亡，不做掉落清算）

        boolean canTomb = data != null
                && data.hasMaster()
                && data.getFavorability() >= 1
                // 2026-12-10 用户定案：一局只能被复活一次，复活过的第二次死亡不再给墓碑
                && !data.isRevived()
                && round != null && GameUtils.isGameRunning(level);

        if (canTomb) {
            JiuhuTombstoneEntity tomb = new JiuhuTombstoneEntity(AddonEntities.JIUHU_TOMBSTONE, level);
            tomb.setOwnerId(fox.getUUID());
            tomb.setMasterId(data.getMaster());
            tomb.setRoundId(round);
            tomb.setOwnerName(fox.getName().getString());
            tomb.moveTo(fox.getX(), fox.getY(), fox.getZ(), fox.getYRot(), 0.0F);
            if (!level.addFreshEntity(tomb)) {
                return;
            }

            data.setTombstone(tomb.getUUID());
            data.sync();
            ACTIVE_TOMBS.put(fox.getUUID(), new TombRecord(tomb.getUUID(), data.getMaster(), level.dimension()));

            // 相机锁定墓碑 + 禁移动 + 禁聊天 + 看不到别人身份（全部由官方组件负责）
            DeathPenaltyComponent penalty = DeathPenaltyComponent.KEY.get(fox);
            if (penalty != null) {
                penalty.setPenaltyWithCameraLimit(-1, tomb, true);
                penalty.sync();
            }
        }
        JiuhuLines.speak(fox, "death");

        // 已经用掉唯一一次复活机会：明确告诉主人「救不回来了」，免得他满地图找墓碑
        if (data != null && data.hasMaster() && data.isRevived() && level.getServer() != null) {
            ServerPlayer master = level.getServer().getPlayerList().getPlayer(data.getMaster());
            if (master != null) {
                master.displayClientMessage(Component.translatable(
                        "message.xiaoyu.jiuhu.revive_used", fox.getName().getString()), true);
            }
        }
    }

    /** 移除该玩家的尸体（官方在死亡点生成的 {@link PlayerBodyEntity}）。 */
    private static void removeCorpses(ServerPlayer fox) {
        if (!(fox.level() instanceof ServerLevel level)) {
            return;
        }
        AABB box = fox.getBoundingBox().inflate(16.0D);
        for (PlayerBodyEntity body : level.getEntitiesOfClass(PlayerBodyEntity.class, box)) {
            if (fox.getUUID().equals(body.getPlayerUuid())) {
                body.discard();
            }
        }
    }

    // ============================================================
    // 复活（§6.3）
    // ============================================================

    /**
     * 主人右键墓碑 → 复活酒狐。
     *
     * <p>代价：主人当前 SAN 的 8/9（剩 1/9）、全部物品（含钥匙信件）、全部金币。
     * 这就是「真下血本」的设计，别偷偷放宽。
     */
    public static InteractionResult tryRevive(ServerPlayer clicker, JiuhuTombstoneEntity tomb) {
        if (clicker == null || tomb == null) {
            return InteractionResult.PASS;
        }
        ServerLevel level = clicker.serverLevel();
        UUID round = currentRound(level);
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(level);
        if (tomb.isRemoved() || tomb.level() != level || round == null || !round.equals(tomb.getRoundId())
                || isTombstoneInvalidated(tomb.getUUID())
                || game == null || !game.isRunning()
                || !PlayerParticipation.isActive(clicker) || MatchRestStateApi.isResting(clicker)
                || clicker.distanceToSqr(tomb) > 36.0D
                || game.getRole(clicker) == null || !clicker.getUUID().equals(tomb.getMasterId())
                || tomb.getOwnerId() == null) {
            return InteractionResult.FAIL;
        }
        ServerPlayer fox = level.getServer().getPlayerList().getPlayer(tomb.getOwnerId());
        boolean resting = fox != null && MatchRestStateApi.isResting(fox);
        if (fox == null || (!resting && (fox.level() != level || !fox.isSpectator()))
                || !JiuhuRoles.isJiuhu(game, fox)) {
            return InteractionResult.FAIL;
        }
        JiuhuRoleData data = JiuhuRoles.data(fox);
        if (data == null || !clicker.getUUID().equals(data.getMaster()) || !tomb.getUUID().equals(data.getTombstone())) {
            return InteractionResult.FAIL;
        }
        // 上游复活完成以后才收取代价（若酒狐处于休息区，RestAreaKillMixin 会先行迁回对局维度）。
        GameUtils.revivePlayer(fox, tomb.getX(), tomb.getY(), tomb.getZ());
        if (fox.level() != level) {
            fox.teleportTo(level, tomb.getX(), tomb.getY(), tomb.getZ(), fox.getYRot(), fox.getXRot());
        }
        if (!PlayerParticipation.isActive(fox) || fox.level() != level) {
            XiaoyuAddon.LOGGER.warn("[xiaoyu] 酒狐墓碑复活未到达本维度存活态，取消扣费与销毁墓碑: fox={} dim={}",
                    fox.getGameProfile().getName(), fox.level().dimension().location());
            return InteractionResult.FAIL;
        }
        fox.setHealth(fox.getMaxHealth());

        // ① 扣 SAN：剩 1/9（任务与吃喝仍然可以回涨，这里不做任何锁）
        SREPlayerMoodComponent mood = SREPlayerMoodComponent.KEY.get(clicker);
        if (mood != null) {
            mood.setMood(mood.getMood() / 9.0F);
            mood.sync();
        }
        // ② 清空主人的全部物品（含钥匙 / 信件）与金币并立刻同步容器视图
        clicker.getInventory().clearContent();
        clicker.getInventory().setChanged();
        clicker.containerMenu.broadcastChanges();
        SREPlayerShopComponent shop = SREPlayerShopComponent.KEY.get(clicker);
        if (shop != null) {
            shop.replaceBalance(0, LedgerCategory.MODIFIER_EFFECT);
            shop.sync();
        }
        data.setTombstone(null);
        data.setRevived(true);
        data.sync();
        ACTIVE_TOMBS.remove(fox.getUUID());
        INVALIDATED_TOMBS.add(tomb.getUUID());
        DeathPenaltyComponent penalty = DeathPenaltyComponent.KEY.get(fox);
        if (penalty != null) {
            penalty.clearAll();
            penalty.sync();
        }
        tomb.discard();

        clicker.displayClientMessage(Component.translatable(
                "message.xiaoyu.jiuhu.revived_master", fox.getName().getString()), true);
        JiuhuLines.speak(fox, "revive");
        return InteractionResult.SUCCESS;
    }

    // ============================================================
    // 对局结束 / 换职业
    // ============================================================

    /** 对局结束清扫：拆掉全部墓碑、解除相机锁、清空角色数据。 */
    public static void cleanupRoundEnd(MinecraftServer server) {
        if (server == null) {
            return;
        }
        ACTIVE_TOMBS.clear();
        FOX_TO_MASTER.clear();
        PENDING_MASTER_GONE_ON_JOIN.clear();
        INVALIDATED_TOMBS.clear();
        BEGGING.clear();
        FROM_CAKE.clear();
        int removed = 0;
        for (ServerLevel level : server.getAllLevels()) {
            for (JiuhuTombstoneEntity tomb : level.getEntities(AddonEntities.JIUHU_TOMBSTONE, entity -> true)) {
                tomb.discard();
                removed++;
            }
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            JiuhuRoleData data = JiuhuRoles.data(player);
            if (data == null) {
                continue;
            }
            DeathPenaltyComponent penalty = DeathPenaltyComponent.KEY.get(player);
            if (penalty != null && penalty.hasPenalty()) {
                penalty.clearAll();
                penalty.sync();
            }
            data.resetForNewRound();
            data.sync();
        }
        if (removed > 0) {
            XiaoyuAddon.LOGGER.info("[xiaoyu] 酒狐：对局结束移除墓碑 {} 个", removed);
        }
    }

    /** 拆掉某个酒狐的墓碑（主人消失 / 换职业时用）。 */
    private static void discardTombstone(ServerPlayer fox, JiuhuRoleData data) {
        ACTIVE_TOMBS.remove(fox.getUUID());
        UUID tombId = data.getTombstone();
        data.setTombstone(null);
        data.sync();
        if (tombId == null) {
            return;
        }
        INVALIDATED_TOMBS.add(tombId);
        if (fox.getServer() == null) {
            return;
        }
        for (ServerLevel lvl : fox.getServer().getAllLevels()) {
            Entity entity = lvl.getEntity(tombId);
            if (entity != null) {
                entity.discard();
            }
        }
    }

    /** 方便别处判断「这个实体是不是墓碑」。 */
    public static boolean isTombstone(Entity entity) {
        return entity instanceof JiuhuTombstoneEntity;
    }

    /** 墓主人（酒狐）是否已经不在线（墓碑还在时会用）。 */
    public static ServerPlayer resolveFox(ServerPlayer any, UUID foxId) {
        return any.getServer() == null ? null : any.getServer().getPlayerList().getPlayer(foxId);
    }
}
